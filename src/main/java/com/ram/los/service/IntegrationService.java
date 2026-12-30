package com.ram.los.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.IntegrationConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.dto.IntegrationView;
import com.ram.los.entity.Application;
import com.ram.los.entity.FormSubmission;
import com.ram.los.entity.IntegrationCall;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.enums.Role;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationProvider;
import com.ram.los.integration.IntegrationResult;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.repository.IntegrationCallRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;

import lombok.extern.slf4j.Slf4j;

/** Runs outside services for a file, logs every call, and blocks stages until required checks pass. */
@Slf4j
@Service
public class IntegrationService {

    private final IntegrationCallRepository callRepo;
    private final ApplicationRepository appRepo;
    private final FormSubmissionRepository formRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final FormEngine engine;
    private final ConsentService consents;
    private final Map<String, IntegrationProvider> providers = new HashMap<>();

    public IntegrationService(IntegrationCallRepository callRepo, ApplicationRepository appRepo,
                              FormSubmissionRepository formRepo, StageHistoryRepository historyRepo,
                              LosProperties props, FormEngine engine, ConsentService consents,
                              List<IntegrationProvider> all) {
        this.callRepo = callRepo;
        this.appRepo = appRepo;
        this.formRepo = formRepo;
        this.historyRepo = historyRepo;
        this.props = props;
        this.engine = engine;
        this.consents = consents;
        all.forEach(p -> providers.put(key(p.kind(), p.provider()), p));
    }

    /** True if an implementation exists for this kind and provider name (used by the config check). */
    public boolean hasProvider(IntegrationKind kind, String provider) {
        return providers.containsKey(key(kind, provider));
    }

    // ================= queries =================

    @Transactional(readOnly = true)
    public List<IntegrationView> list(Long appId, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        if (cfg.integrations() == null) return List.of();

        List<IntegrationCall> calls = callRepo.findByApplicationIdOrderByCalledAtDescIdDesc(appId);
        List<IntegrationView> out = new ArrayList<>();
        for (IntegrationConfig ic : cfg.integrations()) {
            List<IntegrationCall> mine = calls.stream().filter(c -> c.getKind() == ic.kind()).toList();
            out.add(view(app, cfg, ic, mine, user));
        }
        return out;
    }

    /** The latest successful response of each kind, for forms to pre-fill from. */
    public Map<IntegrationKind, Map<String, Object>> latestResults(Long appId) {
        Map<IntegrationKind, Map<String, Object>> out = new EnumMap<>(IntegrationKind.class);
        for (IntegrationCall c : callRepo.findByApplicationIdOrderByCalledAtDescIdDesc(appId))
            if (c.getStatus() == IntegrationStatus.SUCCESS && !out.containsKey(c.getKind()))
                out.put(c.getKind(), engine.read(c.getResponse()));
        return out;
    }

    // ================= commands =================

    @Transactional
    public IntegrationView run(Long appId, IntegrationKind kind, CurrentUser user) {
        return run(appId, kind, false, user);
    }

    /** 'consent': the customer agreed just now. Needed for credit and bank data unless an earlier consent is valid. */
    @Transactional
    public IntegrationView run(Long appId, IntegrationKind kind, boolean consent, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        IntegrationConfig ic = configFor(cfg, kind);

        if (app.getStatus() != AppStatus.ACTIVE) throw new WorkflowException("Application is " + app.getStatus());
        if (ic.role() != user.role())
            throw new ForbiddenActionException(kind.title() + " is run by " + ic.role());
        if (stageIndex(cfg, app.getCurrentStage()) < stageIndex(cfg, ic.fromStage()))
            throw new WorkflowException(kind.title() + " is available from " + ic.fromStage());

        if (kind.needsConsent()) consents.require(app, kind.consentPurpose(), consent, user);

        IntegrationProvider provider = providers.get(key(kind, ic.provider()));
        Map<String, Map<String, Object>> forms = new HashMap<>();
        for (FormSubmission f : formRepo.findByApplicationId(appId)) forms.put(f.getFormKey(), engine.read(f.getData()));

        long start = System.nanoTime();
        IntegrationResult result = provider.call(new IntegrationContext(app, forms));
        int ms = (int) ((System.nanoTime() - start) / 1_000_000);

        saveCall(app, ic, result, ms, user);

        // a passed check can update the application, e.g. the bureau score replaces the declared one
        String reason = kind.title() + " (" + result.status() + "): " + result.summary();
        if (result.status() == IntegrationStatus.SUCCESS && !result.appUpdates().isEmpty()) {
            List<String> changes = new ArrayList<>();
            result.appUpdates().forEach((field, value) -> {
                String change = engine.setAppValue(app, field, value);
                if (change != null) changes.add(change);
            });
            if (!changes.isEmpty()) {
                appRepo.save(app);
                reason += " [" + String.join(", ", changes) + "]";
            }
        }
        record(app, reason, user);
        log.info("{} via {} for application {} by {}: {} in {} ms",
                kind, ic.provider(), appId, user.username(), result.status(), ms);

        List<IntegrationCall> mine = callRepo.findByApplicationIdOrderByCalledAtDescIdDesc(appId).stream()
                .filter(c -> c.getKind() == kind).toList();
        return view(app, cfg, ic, mine, user);
    }

    // ================= before an application exists (quick start) =================

    /** True if the client uses this check. */
    public boolean offers(ClientConfig cfg, IntegrationKind kind) {
        return cfg.integrations() != null && cfg.integrations().stream().anyMatch(ic -> ic.kind() == kind);
    }

    /** Runs a check without saving anything. */
    public IntegrationResult check(ClientConfig cfg, IntegrationKind kind, IntegrationContext ctx) {
        return providers.get(key(kind, configFor(cfg, kind).provider())).call(ctx);
    }

    /** Records an earlier check on the new application, so it counts where a stage requires it. */
    public void attach(Application app, IntegrationKind kind, IntegrationResult result, CurrentUser user) {
        saveCall(app, configFor(config(app), kind), result, 0, user);
        record(app, kind.title() + " (" + result.status() + "): " + result.summary() + " [quick start]", user);
    }

    private void saveCall(Application app, IntegrationConfig ic, IntegrationResult result, int ms, CurrentUser user) {
        IntegrationCall call = new IntegrationCall();
        call.setApplicationId(app.getId());
        call.setKind(ic.kind());
        call.setProvider(ic.provider());
        call.setStatus(result.status());
        call.setSummary(truncate(result.summary(), 300));
        call.setRequest(engine.write(result.request()));
        call.setResponse(engine.write(result.response()));
        call.setDurationMs(ms);
        call.setCalledBy(user.actor());
        call.setCalledAt(LocalDateTime.now());
        callRepo.save(call);
    }

    // ================= autopilot =================

    /**
     * Checks marked auto-run that belong to the current stage and haven't passed. One that failed
     * is tried again only if the form was submitted since ('formSubmitted').
     */
    public List<IntegrationKind> dueForAutoRun(Application app, LocalDateTime formSubmitted) {
        ClientConfig cfg = config(app);
        if (cfg.integrations() == null) return List.of();
        List<IntegrationCall> calls = callRepo.findByApplicationIdOrderByCalledAtDescIdDesc(app.getId());
        return cfg.integrations().stream()
                .filter(ic -> Boolean.TRUE.equals(ic.autoRun()))
                .filter(ic -> app.getCurrentStage().equals(ic.requiredBy() != null ? ic.requiredBy() : ic.fromStage()))
                .map(IntegrationConfig::kind)
                .filter(kind -> calls.stream().filter(c -> c.getKind() == kind).findFirst()
                        .map(last -> last.getStatus() != IntegrationStatus.SUCCESS
                                && formSubmitted != null && formSubmitted.isAfter(last.getCalledAt()))
                        .orElse(true))
                .toList();
    }

    public Role roleFor(Application app, IntegrationKind kind) {
        return configFor(config(app), kind).role();
    }

    // ================= gate (called by the workflow) =================

    /** A stage can't be left until the integrations it requires have passed. */
    public void checkBeforeLeaving(Application app, String stage) {
        ClientConfig cfg = config(app);
        if (cfg.integrations() == null) return;
        List<IntegrationCall> calls = callRepo.findByApplicationIdOrderByCalledAtDescIdDesc(app.getId());
        for (IntegrationConfig ic : cfg.integrations()) {
            if (!stage.equals(ic.requiredBy())) continue;
            IntegrationCall last = calls.stream().filter(c -> c.getKind() == ic.kind()).findFirst().orElse(null);
            if (last == null)
                throw new WorkflowException(notRunYet(ic.kind()));
            if (last.getStatus() != IntegrationStatus.SUCCESS)
                throw new WorkflowException(ic.kind().title() + " did not pass: " + last.getSummary()
                        + ". Correct the details and run it again");
        }
    }

    static String notRunYet(IntegrationKind kind) {
        return "Run " + kind.title() + " first";
    }

    // ================= helpers =================

    private IntegrationView view(Application app, ClientConfig cfg, IntegrationConfig ic,
                                 List<IntegrationCall> calls, CurrentUser user) {
        IntegrationCall last = calls.isEmpty() ? null : calls.get(0);
        boolean active = app.getStatus() == AppStatus.ACTIVE;
        boolean reached = stageIndex(cfg, app.getCurrentStage()) >= stageIndex(cfg, ic.fromStage());
        boolean canRun = active && reached && ic.role() == user.role();
        boolean hide = CreditPrivacy.restricted(ic.kind()) && !cfg.creditVisibleTo(user.role());
        boolean requiredNow = active && app.getCurrentStage().equals(ic.requiredBy());
        return new IntegrationView(ic.kind(), ic.kind().title(), ic.provider(), ic.fromStage(), ic.role(),
                ic.requiredBy(), canRun, requiredNow,
                last == null ? null : last.getStatus(), last == null ? null : hide ? CreditPrivacy.summary(last.getStatus()) : last.getSummary(),
                last == null ? null : last.getCalledBy(), last == null ? null : last.getCalledAt(),
                last == null ? null : last.getDurationMs(),
                last == null ? null : hide ? CreditPrivacy.response(ic.kind(), engine.read(last.getResponse()))
                        : engine.read(last.getResponse()), calls.size(),
                canRun && ic.kind().needsConsent() && !consents.valid(app.getId(), ic.kind().consentPurpose()));
    }

    private IntegrationConfig configFor(ClientConfig cfg, IntegrationKind kind) {
        if (cfg.integrations() != null)
            for (IntegrationConfig ic : cfg.integrations()) if (ic.kind() == kind) return ic;
        throw new NotFoundException(kind.title() + " is not set up for this client");
    }

    private int stageIndex(ClientConfig cfg, String name) {
        List<StageConfig> stages = cfg.stages();
        for (int i = 0; i < stages.size(); i++) if (stages.get(i).name().equals(name)) return i;
        throw new WorkflowException("Unknown stage: " + name);
    }

    private Application scoped(Long appId, CurrentUser user) {
        return appRepo.findById(appId)
                .filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
    }

    private ClientConfig config(Application app) {
        return props.clients().get(app.getClientId().toLowerCase());
    }

    private void record(Application app, String reason, CurrentUser user) {
        StageHistory h = new StageHistory();
        h.setApplicationId(app.getId());
        h.setToStage(app.getCurrentStage());
        h.setAction(HistoryAction.INTEGRATION_CALL);
        h.setReason(truncate(reason, 500));
        h.setActedBy(user.actor());
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }

    private static String key(IntegrationKind kind, String provider) {
        return kind + ":" + provider;
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
