package com.ram.los.service;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.dto.CreateApplicationRequest;
import com.ram.los.entity.Application;
import com.ram.los.entity.StageHistory;
import com.ram.los.entity.Track;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.Role;
import com.ram.los.enums.TrackStatus;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.repository.TrackRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkflowService {

    private static final String SYSTEM = "SYSTEM";

    private final ApplicationRepository appRepo;
    private final TrackRepository trackRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final RuleEngine ruleEngine;

    // ================= commands =================

    @Transactional
    public Application create(CreateApplicationRequest req) {
        String clientId = req.clientId().trim().toUpperCase();
        ClientConfig cfg = configFor(clientId);

        Application app = new Application();
        app.setClientId(clientId);
        app.setApplicantName(req.applicantName().trim());
        app.setEmploymentType(req.employmentType());
        app.setIncome(req.income());
        app.setExistingEmi(req.existingEmi());
        app.setPropertyValue(req.propertyValue());
        app.setLoanAmount(req.loanAmount());
        app.setTenureMonths(req.tenureMonths());
        app.setCibilScore(req.cibilScore());

        String first = cfg.stages().get(0).name();
        app.setCurrentStage(first);
        app.setStatus(AppStatus.ACTIVE);

        Application saved = appRepo.save(app);
        record(saved.getId(), null, first, HistoryAction.CREATE, null, SYSTEM);
        log.info("Created application {} for {}", saved.getId(), clientId);
        return saved;
    }

    @Transactional
    public Application move(Long id, Role role) {
        Application app = getApplication(id);
        ClientConfig cfg = configFor(app.getClientId());
        List<StageConfig> stages = cfg.stages();

        checkActive(app);
        int idx = indexOf(stages, app.getCurrentStage());
        checkOwner(stages.get(idx), role);
        if (idx == stages.size() - 1) throw new WorkflowException("Already at final stage");

        String from = app.getCurrentStage();
        String next = stages.get(idx + 1).name();

        if (next.equals(cfg.gateStage())) checkTracksCleared(id);
        if (next.equals(cfg.trackStartStage())) createTracks(app, cfg);

        app.setCurrentStage(next);
        if (idx + 1 == stages.size() - 1) app.setStatus(AppStatus.COMPLETED);
        appRepo.save(app);

        record(id, from, next, HistoryAction.MOVE, null, role.name());
        log.info("Application {} moved {} -> {} by {}", id, from, next, role);
        return app;
    }

    @Transactional
    public Application sendBack(Long id, String toStage, String reason, Role role) {
        if (toStage == null || toStage.isBlank()) throw new WorkflowException("toStage is required");

        Application app = getApplication(id);
        List<StageConfig> stages = configFor(app.getClientId()).stages();

        checkActive(app);
        int current = indexOf(stages, app.getCurrentStage());
        checkOwner(stages.get(current), role);
        int target = indexOf(stages, toStage);
        if (target >= current) throw new WorkflowException("Can only send back to an earlier stage");

        String from = app.getCurrentStage();
        app.setCurrentStage(toStage);
        appRepo.save(app);

        record(id, from, toStage, HistoryAction.SEND_BACK, reason.trim(), role.name());
        log.info("Application {} sent back {} -> {} by {}: {}", id, from, toStage, role, reason);
        return app;
    }

    @Transactional
    public Application reject(Long id, String reason, Role role) {
        Application app = getApplication(id);
        List<StageConfig> stages = configFor(app.getClientId()).stages();

        checkActive(app);
        checkOwner(stages.get(indexOf(stages, app.getCurrentStage())), role);

        app.setStatus(AppStatus.REJECTED);
        appRepo.save(app);

        record(id, app.getCurrentStage(), app.getCurrentStage(), HistoryAction.REJECT, reason.trim(), role.name());
        log.info("Application {} rejected at {} by {}: {}", id, app.getCurrentStage(), role, reason);
        return app;
    }

    @Transactional
    public Track updateTrack(Long trackId, TrackStatus status) {
        Track t = trackRepo.findById(trackId)
                .orElseThrow(() -> new NotFoundException("Track " + trackId + " not found"));
        checkActive(getApplication(t.getApplicationId()));

        t.setStatus(status);
        t.setClearedAt(status == TrackStatus.CLEARED ? LocalDateTime.now() : null);
        log.info("Track {} ({}) of application {} -> {}", trackId, t.getTrackType(), t.getApplicationId(), status);
        return trackRepo.save(t);
    }

    // ================= queries =================

    @Transactional(readOnly = true)
    public Application getApplication(Long id) {
        return appRepo.findById(id)
                .orElseThrow(() -> new NotFoundException("Application " + id + " not found"));
    }

    @Transactional(readOnly = true)
    public List<Application> listApplications() {
        return appRepo.findAll();
    }

    @Transactional(readOnly = true)
    public List<Track> getTracks(Long appId) {
        getApplication(appId);
        return trackRepo.findByApplicationId(appId);
    }

    @Transactional(readOnly = true)
    public List<StageHistory> getHistory(Long appId) {
        getApplication(appId);
        return historyRepo.findByApplicationIdOrderByActedAtAsc(appId);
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
        if (!trackRepo.findByApplicationId(appId).isEmpty()) return; // already created
        for (String type : cfg.tracks()) saveTrack(appId, type, "DEFAULT");
        ruleEngine.fire(app, cfg.rules()).forEach((type, reason) -> {
            if (!cfg.tracks().contains(type)) saveTrack(appId, type, "RULE: " + reason);
        });
    }

    private void saveTrack(Long appId, String type, String trigger) {
        Track t = new Track();
        t.setApplicationId(appId);
        t.setTrackType(type);
        t.setStatus(TrackStatus.PENDING);
        t.setTriggeredBy(trigger);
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
        StageHistory h = new StageHistory();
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