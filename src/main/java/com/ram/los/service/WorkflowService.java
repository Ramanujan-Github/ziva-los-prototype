package com.ram.los.service;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.config.LosProperties.TrackFlowDef;
import com.ram.los.dto.CreateApplicationRequest;
import com.ram.los.entity.Application;
import com.ram.los.entity.CkycSession;
import com.ram.los.entity.StageHistory;
import com.ram.los.entity.Track;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.Role;
import com.ram.los.enums.TrackStatus;
import com.ram.los.exception.BadRequestException;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.repository.TrackRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowService {

    private final ApplicationRepository appRepo;
    private final TrackRepository trackRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final RuleEngine ruleEngine;
    private final DocumentService documentService;
    private final FormService formService;
    private final IntegrationService integrationService;
    private final CkycService ckycService;
    private final ObligationService obligationService;
    private final CoApplicantService coApplicantService;

    // ================= commands =================

    @Transactional
    public Application create(CreateApplicationRequest req, CurrentUser user) {
        if (user.role() != Role.SALES)
            throw new ForbiddenActionException("Only SALES can create applications");
        ClientConfig cfg = configFor(user.clientId());

        // from CKYC: the name is the one in the fetched record, whatever the request says
        CkycSession ckyc = req.ckycId() == null ? null : ckycService.forNewLead(req.ckycId(), user);
        String verifiedName = ckyc == null ? null : ckycService.fetchedName(ckyc);

        Application saved = save(req, verifiedName != null ? verifiedName : req.applicantName().trim(),
                cfg.ckyc() == null ? null : ckycService.auditNote(ckyc), req.existingEmi(), cfg, user);
        if (ckyc != null) ckycService.link(ckyc, saved.getId());
        return saved;
    }

    /** Creates a lead whose details were already checked by the quick start. 'declaredEmi' is what the customer said, if asked. */
    @Transactional
    public Application createVerified(CreateApplicationRequest req, BigDecimal declaredEmi, String note, CurrentUser user) {
        if (user.role() != Role.SALES)
            throw new ForbiddenActionException("Only SALES can create applications");
        return save(req, req.applicantName(), note, declaredEmi, configFor(user.clientId()), user);
    }

    private Application save(CreateApplicationRequest req, String name, String note, BigDecimal declaredEmi,
                             ClientConfig cfg, CurrentUser user) {
        Application app = new Application();
        app.setClientId(user.clientId());
        app.setApplicantName(name);
        app.setEmploymentType(req.employmentType());
        app.setIncome(req.income());
        app.setExistingEmi(req.existingEmi());
        app.setDeclaredEmi(declaredEmi);
        app.setPropertyValue(req.propertyValue());
        app.setLoanAmount(req.loanAmount());
        app.setTenureMonths(req.tenureMonths());
        app.setCibilScore(req.cibilScore());

        String first = cfg.stages().get(0).name();
        app.setCurrentStage(first);
        app.setStatus(AppStatus.ACTIVE);

        Application saved = appRepo.save(app);
        record(saved.getId(), null, first, HistoryAction.CREATE, note, user.actor());
        log.info("Application {} created for {} by {}", saved.getId(), user.clientId(), user.username());
        return saved;
    }

    @Transactional
    public Application move(Long id, CurrentUser user) {
        return move(id, null, user);
    }

    /** 'note' goes in the audit trail. */
    @Transactional
    public Application move(Long id, String note, CurrentUser user) {
        Application app = getApplication(id, user);
        ClientConfig cfg = configFor(app.getClientId());
        List<StageConfig> stages = cfg.stages();

        checkActive(app);
        int idx = indexOf(stages, app.getCurrentStage());
        checkOwner(stages.get(idx), user.role());
        if (idx == stages.size() - 1) throw new WorkflowException("Already at final stage");

        String from = app.getCurrentStage();
        documentService.checkBeforeLeaving(app, from);
        formService.checkBeforeLeaving(app, from);
        integrationService.checkBeforeLeaving(app, from);
        obligationService.checkBeforeLeaving(app, from);
        coApplicantService.checkBeforeLeaving(app, from);

        String next = stages.get(idx + 1).name();
        if (next.equals(cfg.gateStage())) checkTracksCleared(id);
        if (next.equals(cfg.trackStartStage())) createTracks(app, cfg);

        app.setCurrentStage(next);
        if (idx + 1 == stages.size() - 1) app.setStatus(AppStatus.COMPLETED);
        appRepo.save(app);

        record(id, from, next, HistoryAction.MOVE, note, user.actor());
        log.info("Application {} moved {} -> {} by {}", id, from, next, user.username());
        return app;
    }

    @Transactional
    public Application sendBack(Long id, String toStage, String reason, String category, CurrentUser user) {
        if (toStage == null || toStage.isBlank()) throw new WorkflowException("toStage is required");

        Application app = getApplication(id, user);
        ClientConfig cfg = configFor(app.getClientId());
        List<StageConfig> stages = cfg.stages();

        // R7: a reason category is required when the client has defined them
        if (cfg.sendBackReasons() != null && !cfg.sendBackReasons().isEmpty()) {
            if (category == null || category.isBlank())
                throw new BadRequestException("Choose a reason category for the send-back");
            if (cfg.sendBackReasons().stream().noneMatch(c -> c.code().equals(category)))
                throw new BadRequestException("Unknown reason category: " + category);
        }

        checkActive(app);
        int current = indexOf(stages, app.getCurrentStage());
        checkOwner(stages.get(current), user.role());
        int target = indexOf(stages, toStage);
        if (target >= current) throw new WorkflowException("Can only send back to an earlier stage");

        String from = app.getCurrentStage();
        app.setCurrentStage(toStage);
        appRepo.save(app);

        record(id, from, toStage, HistoryAction.SEND_BACK, reason.trim(), user.actor(),
                category == null || category.isBlank() ? null : category);
        log.info("Application {} sent back {} -> {} by {}: {}", id, from, toStage, user.username(), reason);
        return app;
    }

    @Transactional
    public Application reject(Long id, String reason, CurrentUser user) {
        Application app = getApplication(id, user);
        List<StageConfig> stages = configFor(app.getClientId()).stages();

        checkActive(app);
        checkOwner(stages.get(indexOf(stages, app.getCurrentStage())), user.role());

        app.setStatus(AppStatus.REJECTED);
        appRepo.save(app);

        record(id, app.getCurrentStage(), app.getCurrentStage(), HistoryAction.REJECT, reason.trim(), user.actor());
        log.info("Application {} rejected by {}: {}", id, user.username(), reason);
        return app;
    }

    
    // ================= queries (always client-scoped) =================

    @Transactional(readOnly = true)
    public Application getApplication(Long id, CurrentUser user) {
        return appRepo.findById(id)
                .filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + id + " not found"));
    }

    @Transactional(readOnly = true)
    public List<Application> listApplications(CurrentUser user) {
        return appRepo.findByClientIdOrderByIdAsc(user.clientId());
    }

    

    @Transactional(readOnly = true)
    public List<StageHistory> getHistory(Long appId, CurrentUser user) {
        Application app = getApplication(appId, user);
        List<StageHistory> all = historyRepo.findByApplicationIdOrderByActedAtAsc(appId);
        return configFor(app.getClientId()).creditVisibleTo(user.role()) ? all
                : all.stream().map(WorkflowService::withoutCreditDetails).toList();
    }

    /** The same entry without credit results, as a copy: the stored one is never changed. */
    private static StageHistory withoutCreditDetails(StageHistory h) {
        StageHistory c = new StageHistory();
        c.setId(h.getId());
        c.setApplicationId(h.getApplicationId());
        c.setFromStage(h.getFromStage());
        c.setToStage(h.getToStage());
        c.setAction(h.getAction());
        c.setReason(h.getAction() == HistoryAction.OBLIGATIONS ? "Existing EMIs checked by credit"
                : CreditPrivacy.historyReason(h.getReason()));
        c.setCategory(h.getCategory());
        c.setActedBy(h.getActedBy());
        c.setActedAt(h.getActedAt());
        return c;
    }

    /** Everything that stops the file leaving its current stage. Empty if it can move. */
    public List<String> blockers(Application app) {
        ClientConfig cfg = configFor(app.getClientId());
        int idx = indexOf(cfg.stages(), app.getCurrentStage());
        if (idx == cfg.stages().size() - 1) return List.of();
        String stage = app.getCurrentStage();
        List<String> out = new ArrayList<>();
        collect(out, () -> formService.checkBeforeLeaving(app, stage));
        collect(out, () -> integrationService.checkBeforeLeaving(app, stage));
        collect(out, () -> obligationService.checkBeforeLeaving(app, stage));
        collect(out, () -> coApplicantService.checkBeforeLeaving(app, stage));
        collect(out, () -> documentService.checkBeforeLeaving(app, stage));
        if (cfg.stages().get(idx + 1).name().equals(cfg.gateStage())) collect(out, () -> checkTracksCleared(app.getId()));
        return out;
    }

    private static void collect(List<String> out, Runnable check) {
        try {
            check.run();
        } catch (WorkflowException e) {
            out.add(e.getMessage());
        }
    }

    public ClientConfig configFor(String clientId) {
        if (clientId == null || clientId.isBlank()) throw new WorkflowException("clientId is required");
        ClientConfig cfg = props.clients().get(clientId.toLowerCase());
        if (cfg == null) throw new NotFoundException("Unknown client: " + clientId);
        return cfg;
    }

    // ================= rules =================

    private void checkActive(Application app) {
        if (app.getStatus() != AppStatus.ACTIVE)
            throw new WorkflowException("Application is " + app.getStatus());
    }

    private void checkOwner(StageConfig stage, Role role) {
        if (stage.role() != role)
            throw new ForbiddenActionException("Stage " + stage.name() + " is handled by " + stage.role());
    }

    private void checkTracksCleared(Long appId) {
        List<String> pending = trackRepo.findByApplicationId(appId).stream()
                .filter(t -> t.getStatus() != TrackStatus.CLEARED)
                .map(Track::getTrackType)
                .toList();
        if (!pending.isEmpty())
            throw new WorkflowException("Cannot disburse. Pending tracks: " + pending);
    }

        private void createTracks(Application app, ClientConfig cfg) {
        Long appId = app.getId();
        if (!trackRepo.findByApplicationId(appId).isEmpty()) return;
        for (String type : cfg.tracks()) saveTrack(appId, cfg, type, "DEFAULT");
        ruleEngine.fire(app, cfg.rules()).forEach((type, reason) -> {
            if (!cfg.tracks().contains(type)) saveTrack(appId, cfg, type, "RULE: " + reason);
        });
    }

    private void saveTrack(Long appId, ClientConfig cfg, String type, String trigger) {
        Track t = new Track();
        t.setApplicationId(appId);
        t.setTrackType(type);
        t.setStatus(TrackStatus.PENDING);
        t.setTriggeredBy(trigger);
        TrackFlowDef flow = cfg.flowFor(type);
        if (flow != null) t.setCurrentStep(flow.steps().get(0).key());
        t.setStartedAt(LocalDateTime.now());
        trackRepo.save(t);
    }

    // ================= helpers =================

    private int indexOf(List<StageConfig> stages, String name) {
        for (int i = 0; i < stages.size(); i++)
            if (stages.get(i).name().equals(name)) return i;
        throw new WorkflowException("Unknown stage: " + name);
    }

    private void record(Long appId, String from, String to, HistoryAction action, String reason, String by) {
        record(appId, from, to, action, reason, by, null);
    }

    private void record(Long appId, String from, String to, HistoryAction action, String reason, String by,
                        String category) {
        StageHistory h = new StageHistory();
        h.setCategory(category);
        h.setApplicationId(appId);
        h.setFromStage(from);
        h.setToStage(to);
        h.setAction(action);
        h.setReason(reason);
        h.setActedBy(by);
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }
}