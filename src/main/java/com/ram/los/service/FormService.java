package com.ram.los.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.FieldDef;
import com.ram.los.config.LosProperties.FormDef;
import com.ram.los.config.LosProperties.SectionDef;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.config.LosProperties.TrackStepDef;
import com.ram.los.dto.CreditSummary;
import com.ram.los.dto.FieldChange;
import com.ram.los.dto.FormView;
import com.ram.los.entity.Application;
import com.ram.los.entity.FormSubmission;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.FormStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.FormValidationException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/** Forms attached to workflow stages. The field rules themselves live in FormEngine. */
@Slf4j
@Service
@RequiredArgsConstructor
public class FormService {

    private final FormSubmissionRepository repo;
    private final ApplicationRepository appRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final FormEngine engine;
    private final CreditCalc creditCalc;
    private final IntegrationService integrations;
    private final KycPrefill kyc;
    private final ObligationService obligations;
    private final CoApplicantService coApplicants;

    /** Dedupe: other applications whose lead form has the same PAN. */
    private static final String DEDUPE_FORM = "lead";
    private static final String DEDUPE_FIELD = "pan";

    // ================= queries =================

    /** Forms of the current and earlier stages, with values (saved or pre-filled). */
    @Transactional(readOnly = true)
    public List<FormView> forms(Long appId, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        if (cfg.forms() == null || cfg.forms().isEmpty()) return List.of();

        List<StageConfig> stages = cfg.stages();
        int current = indexOf(stages, app.getCurrentStage());
        Map<String, FormSubmission> saved = savedForms(appId);
        Map<String, Map<String, Object>> sources = sources(app, cfg, saved);

        List<FormView> out = new ArrayList<>();
        for (int i = 0; i <= current; i++) {
            StageConfig s = stages.get(i);
            // credit's own forms (CAM, approval) hold the figures sales may not see
            boolean hidden = !cfg.creditVisibleTo(user.role()) && s.role() != user.role() && cfg.creditVisibleTo(s.role());
            if (s.form() != null && !hidden) out.add(view(app, cfg, s, saved, sources, i == current, user));
        }
        return out;
    }

    // ================= commands =================

    @Transactional
    public FormView save(Long appId, String formKey, Map<String, Object> data, boolean submit, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        if (app.getStatus() != AppStatus.ACTIVE) throw new WorkflowException("Application is " + app.getStatus());

        StageConfig stage = cfg.stages().get(indexOf(cfg.stages(), app.getCurrentStage()));
        if (!formKey.equals(stage.form()))
            throw new WorkflowException("Form '" + formKey + "' is not open at stage " + stage.name());
        if (stage.role() != user.role())
            throw new ForbiddenActionException("Stage " + stage.name() + " is handled by " + stage.role());

        Map<String, FormSubmission> before = savedForms(appId);
        String blocked = makerCheckerBlock(cfg, stage, before, user);
        if (blocked != null) throw new ForbiddenActionException(blocked);

        Map<String, Map<String, Object>> sources = sources(app, cfg, before);
        FormDef def = engine.withLocks(cfg.forms().get(formKey), app, sources);
        Map<String, Object> clean = engine.sanitize(def, data);
        // read-only values (calculations, earlier results) always come from the server
        engine.refreshReadonly(def, clean, app, sources);

        if (submit) {
            obligations.checkBeforeLeaving(app, stage.name());
            coApplicants.checkBeforeLeaving(app, stage.name());
            Map<String, String> errors = engine.validate(def, clean, app);
            if (!errors.isEmpty()) throw new FormValidationException(errors);
            checkApprovalLimit(cfg, stage, clean, user);
        }

        LocalDateTime now = LocalDateTime.now();
        FormSubmission sub = repo.findByApplicationIdAndFormKey(appId, formKey).orElseGet(FormSubmission::new);
        sub.setApplicationId(appId);
        sub.setFormKey(formKey);
        sub.setData(engine.write(clean));
        sub.setStatus(submit ? FormStatus.SUBMITTED : FormStatus.DRAFT);
        sub.setUpdatedBy(user.actor());
        sub.setUpdatedAt(now);

        if (submit) {
            sub.setSubmittedBy(user.actor());
            sub.setSubmittedAt(now);
            engine.applyBinds(def, clean, app);
            appRepo.save(app);
            record(app, def.title(), user);
            log.info("Form {} submitted for application {} by {}", formKey, appId, user.username());
        }
        repo.save(sub);

        Map<String, FormSubmission> saved = savedForms(appId);
        return view(app, cfg, stage, saved, sources(app, cfg, saved), true, user);
    }

    // ================= gate (called by the workflow) =================

    public void checkBeforeLeaving(Application app, String stageName) {
        ClientConfig cfg = config(app);
        StageConfig stage = cfg.stages().get(indexOf(cfg.stages(), stageName));
        if (stage.form() == null) return;

        boolean submitted = repo.findByApplicationIdAndFormKey(app.getId(), stage.form())
                .map(s -> s.getStatus() == FormStatus.SUBMITTED).orElse(false);
        if (!submitted)
            throw new WorkflowException("Complete and submit \"" + cfg.forms().get(stage.form()).title() + "\" first");
    }

    // ================= building the view =================

    private FormView view(Application app, ClientConfig cfg, StageConfig stage, Map<String, FormSubmission> saved,
                          Map<String, Map<String, Object>> sources, boolean isCurrent, CurrentUser user) {
        FormDef def = engine.withLocks(cfg.forms().get(stage.form()), app, sources);
        FormSubmission sub = saved.get(stage.form());
        Map<String, Object> data = sub == null ? new LinkedHashMap<>() : engine.read(sub.getData());
        if (sub != null && sub.getStatus() == FormStatus.SUBMITTED)
            engine.prefill(def, data, app, sources);            // a submitted form keeps its snapshot
        else
            engine.refreshReadonly(def, data, app, sources);    // otherwise show current values

        boolean editable = isCurrent && app.getStatus() == AppStatus.ACTIVE && stage.role() == user.role();
        String note = editable ? makerCheckerBlock(cfg, stage, saved, user) : null;
        if (note != null) editable = false;

        // while a review is open, show what changed since the reviewed form was submitted
        boolean submitted = sub != null && sub.getStatus() == FormStatus.SUBMITTED;
        List<FieldChange> changes = stage.reviews() != null && isCurrent && !submitted
                ? changesSince(app, cfg, stage.reviews(), saved, sources) : List.of();

        return new FormView(stage.form(), def.title(), stage.name(), stage.role(),
                sub == null ? "NOT_STARTED" : sub.getStatus().name(), editable, def, data,
                sub == null ? null : sub.getSubmittedBy(), sub == null ? null : sub.getSubmittedAt(),
                changes, note);
    }

    // ================= reviews and approval authority =================

    /** Maker-checker: whoever submitted the reviewed form can't act on the review. Null if allowed. */
    private String makerCheckerBlock(ClientConfig cfg, StageConfig stage, Map<String, FormSubmission> saved,
                                     CurrentUser user) {
        if (stage.reviews() == null) return null;
        FormSubmission reviewed = saved.get(stage.reviews());
        if (reviewed == null || !user.actor().equals(reviewed.getSubmittedBy())) return null;
        return "Maker-checker: you submitted the " + cfg.forms().get(stage.reviews()).title()
                + ", so another approver must complete the " + cfg.forms().get(stage.form()).title();
    }

    /** The amount in the stage's limit field must be within the user's approval limit. */
    private void checkApprovalLimit(ClientConfig cfg, StageConfig stage, Map<String, Object> data, CurrentUser user) {
        if (stage.limitField() == null) return;
        BigDecimal limit = cfg.approvalLimit(user.username());
        if (limit == null)
            throw new ForbiddenActionException(user.username() + " has no approval authority");
        BigDecimal amount = FormEngine.toNumber(data.get(stage.limitField()));
        if (amount != null && amount.compareTo(limit) > 0)
            throw new ForbiddenActionException("₹" + amount.toPlainString() + " is above your approval limit of ₹"
                    + limit.toPlainString() + ". A higher authority must approve it.");
    }

    /** Read-only values of a submitted form that are different now (e.g. a valuation approved later). */
    private List<FieldChange> changesSince(Application app, ClientConfig cfg, String formKey,
                                           Map<String, FormSubmission> saved,
                                           Map<String, Map<String, Object>> sources) {
        FormSubmission sub = saved.get(formKey);
        if (sub == null || sub.getStatus() != FormStatus.SUBMITTED) return List.of();

        FormDef def = cfg.forms().get(formKey);
        Map<String, Object> then = engine.read(sub.getData());
        Map<String, Object> now = new LinkedHashMap<>(then);
        engine.refreshReadonly(def, now, app, sources);

        List<FieldChange> out = new ArrayList<>();
        for (SectionDef sec : def.sections()) {
            if (Boolean.TRUE.equals(sec.repeat())) continue;
            for (FieldDef f : sec.fields())
                if (Boolean.TRUE.equals(f.readonly()) && !FormEngine.same(then.get(f.key()), now.get(f.key())))
                    out.add(new FieldChange(f.key(), f.label(), then.get(f.key()), now.get(f.key())));
        }
        return out;
    }

    // ================= helpers =================

    private Map<String, FormSubmission> savedForms(Long appId) {
        return repo.findByApplicationId(appId).stream()
                .collect(Collectors.toMap(FormSubmission::getFormKey, Function.identity()));
    }

    /**
     * What a form can pre-fill from: stage forms (by key), track step forms (by form key),
     * integration results (pan, bureau, pennyDrop, aa), "kyc" and "calc": the credit calculation
     * and dedupe results for this application.
     */
    private Map<String, Map<String, Object>> sources(Application app, ClientConfig cfg,
                                                     Map<String, FormSubmission> saved) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        saved.forEach((k, s) -> out.put(k, engine.read(s.getData())));

        if (cfg.trackFlows() != null)
            cfg.trackFlows().forEach((type, flow) -> {
                for (TrackStepDef st : flow.steps()) {
                    FormSubmission s = saved.get(type + "." + st.key());
                    if (s != null) out.put(st.form(), engine.read(s.getData()));
                }
            });

        // latest passed integration results: bureau.score, aa.avgMonthlyCredit, ...
        integrations.latestResults(app.getId()).forEach((kind, response) -> out.put(kind.source(), response));

        // the customer's identity details, and where they came from
        if (cfg.ckyc() != null || cfg.quickStart() != null) out.put("kyc", kyc.forApplication(app.getId()));

        // declared, reported and paid EMIs, compared
        if (cfg.obligationsCheck() != null) out.put("obligations", obligations.prefillFor(app));

        Map<String, Object> calc = calc(app, cfg, out.get(DEDUPE_FORM));
        out.put("calc", calc);

        // for a review stage: how many values changed since the reviewed form was submitted
        StageConfig stage = cfg.stages().get(indexOf(cfg.stages(), app.getCurrentStage()));
        if (stage.reviews() != null)
            calc.put("changesSinceReview", changesSince(app, cfg, stage.reviews(), saved, out).size());
        return out;
    }

    private Map<String, Object> calc(Application app, ClientConfig cfg, Map<String, Object> dedupeSource) {
        Map<String, Object> c = new HashMap<>();
        c.put("roi", BigDecimal.valueOf(cfg.roi()));
        try {
            CreditSummary s = creditCalc.summarize(app, cfg);
            c.put("emi", s.emi());
            c.put("foirPercent", percent(s.foir()));
            c.put("ltvPercent", percent(s.ltv()));
            c.put("maxByFoir", s.maxByFoir());
            c.put("maxByLtv", s.maxByLtv());
            c.put("eligibleAmount", s.eligibleAmount());
        } catch (WorkflowException e) {
            // not enough data yet to calculate
        }

        Object key = dedupeSource == null ? null : dedupeSource.get(DEDUPE_FIELD);
        if (key != null) {
            List<Long> matches = repo.findMatches(DEDUPE_FORM, DEDUPE_FIELD, key.toString(),
                    app.getClientId(), app.getId());
            c.put("dedupeMatches", matches.size());
            c.put("dedupeIds", matches.isEmpty() ? "None"
                    : matches.stream().map(id -> "#" + id).collect(Collectors.joining(", ")));
        }
        return c;
    }

    private static BigDecimal percent(BigDecimal fraction) {
        return fraction.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }

    private Application scoped(Long appId, CurrentUser user) {
        return appRepo.findById(appId)
                .filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
    }

    private ClientConfig config(Application app) {
        return props.clients().get(app.getClientId().toLowerCase());
    }

    private int indexOf(List<StageConfig> stages, String name) {
        for (int i = 0; i < stages.size(); i++) if (stages.get(i).name().equals(name)) return i;
        throw new WorkflowException("Unknown stage: " + name);
    }

    private void record(Application app, String title, CurrentUser user) {
        StageHistory h = new StageHistory();
        h.setApplicationId(app.getId());
        h.setToStage(app.getCurrentStage());
        h.setAction(HistoryAction.FORM_SUBMITTED);
        h.setReason(title);
        h.setActedBy(user.actor());
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }
}