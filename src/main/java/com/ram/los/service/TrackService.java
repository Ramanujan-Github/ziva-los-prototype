package com.ram.los.service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.FormDef;
import com.ram.los.config.LosProperties.TrackFlowDef;
import com.ram.los.config.LosProperties.TrackStepDef;
import com.ram.los.dto.FormView;
import com.ram.los.dto.TrackResponse;
import com.ram.los.entity.Application;
import com.ram.los.entity.FormSubmission;
import com.ram.los.entity.StageHistory;
import com.ram.los.entity.Track;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.FormStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.Role;
import com.ram.los.enums.TrackStatus;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.FormValidationException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.exception.WorkflowException;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.FormSubmissionRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.repository.TrackRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Verification tracks (Technical, Legal, RCU, Credit verification ...).
 * A track with a flow moves through its steps as each step's form is submitted;
 * the last step's decision clears or fails it. Tracks without a flow are cleared by hand.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TrackService {

    private final TrackRepository trackRepo;
    private final ApplicationRepository appRepo;
    private final FormSubmissionRepository formRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final FormEngine engine;

    // ================= queries =================

    @Transactional(readOnly = true)
    public List<TrackResponse> list(Long appId, CurrentUser user) {
        Application app = scoped(appId, user);
        ClientConfig cfg = config(app);
        Map<String, FormSubmission> saved = savedForms(appId);
        return trackRepo.findByApplicationId(appId).stream()
                .map(t -> view(t, app, cfg, saved, user))
                .toList();
    }

    // ================= commands =================

    /** Save (draft) or submit the open step of a track. Submitting moves the track on. */
    @Transactional
    public TrackResponse saveStep(Long trackId, String stepKey, Map<String, Object> data, boolean submit,
                                  CurrentUser user) {
        Track t = find(trackId);
        Application app = scoped(t.getApplicationId(), user);
        ClientConfig cfg = config(app);
        requireActive(app);

        TrackFlowDef flow = cfg.flowFor(t.getTrackType());
        if (flow == null) throw new WorkflowException(t.getTrackType() + " has no steps; it is cleared directly");
        if (t.getStatus() != TrackStatus.PENDING)
            throw new WorkflowException(t.getTrackType() + " is " + t.getStatus());

        int cur = currentIndex(t, flow);
        TrackStepDef step = flow.steps().get(cur);
        if (!step.key().equals(stepKey))
            throw new WorkflowException("Step '" + stepKey + "' is not open. " + t.getTrackType()
                    + " is at '" + step.title() + "'");
        if (step.role() != user.role())
            throw new ForbiddenActionException("'" + step.title() + "' is done by " + step.role());

        FormDef def = cfg.forms().get(step.form());
        Map<String, Object> clean = engine.sanitize(def, data);
        if (submit) {
            Map<String, String> errors = engine.validate(def, clean, app);
            if (!errors.isEmpty()) throw new FormValidationException(errors);
        }

        LocalDateTime now = LocalDateTime.now();
        String key = submissionKey(t, step);
        FormSubmission sub = formRepo.findByApplicationIdAndFormKey(app.getId(), key).orElseGet(FormSubmission::new);
        sub.setApplicationId(app.getId());
        sub.setFormKey(key);
        sub.setData(engine.write(clean));
        sub.setStatus(submit ? FormStatus.SUBMITTED : FormStatus.DRAFT);
        sub.setUpdatedBy(user.actor());
        sub.setUpdatedAt(now);
        if (submit) {
            sub.setSubmittedBy(user.actor());
            sub.setSubmittedAt(now);
        }
        formRepo.save(sub);

        if (submit) {
            record(app, HistoryAction.TRACK_STEP_SUBMITTED, t.getTrackType() + ": " + step.title(), user);
            if (cur < flow.steps().size() - 1) {
                t.setCurrentStep(flow.steps().get(cur + 1).key());
            } else {
                finish(t, app, step, def, clean, user);
            }
            trackRepo.save(t);
            log.info("Track {} ({}) of application {}: step {} submitted by {}",
                    t.getId(), t.getTrackType(), app.getId(), step.key(), user.username());
        }
        return view(t, app, cfg, savedForms(app.getId()), user);
    }

    /** A failed track can be started again (e.g. after a fresh valuation is ordered). */
    @Transactional
    public TrackResponse reopen(Long trackId, String reason, CurrentUser user) {
        Track t = find(trackId);
        Application app = scoped(t.getApplicationId(), user);
        ClientConfig cfg = config(app);
        requireActive(app);

        TrackFlowDef flow = cfg.flowFor(t.getTrackType());
        if (flow == null) throw new WorkflowException(t.getTrackType() + " has no steps to reopen");
        if (user.role() != Role.CREDIT) throw new ForbiddenActionException("Only CREDIT can reopen a track");
        if (t.getStatus() != TrackStatus.FAILED)
            throw new WorkflowException("Only a failed track can be reopened (this one is " + t.getStatus() + ")");

        // keep what was entered, but every step has to be submitted again
        for (TrackStepDef st : flow.steps())
            formRepo.findByApplicationIdAndFormKey(app.getId(), submissionKey(t, st)).ifPresent(s -> {
                s.setStatus(FormStatus.DRAFT);
                s.setUpdatedBy(user.actor());
                s.setUpdatedAt(LocalDateTime.now());
                formRepo.save(s);
            });

        t.setStatus(TrackStatus.PENDING);
        t.setCurrentStep(flow.steps().get(0).key());
        t.setClearedAt(null);
        trackRepo.save(t);

        record(app, HistoryAction.TRACK_REOPENED, t.getTrackType() + ": " + reason.trim(), user);
        log.info("Track {} ({}) of application {} reopened by {}", t.getId(), t.getTrackType(), app.getId(), user.username());
        return view(t, app, cfg, savedForms(app.getId()), user);
    }

    /** Clear or fail a track that has no flow. */
    @Transactional
    public TrackResponse setStatus(Long trackId, TrackStatus status, CurrentUser user) {
        if (user.role() == Role.SALES)
            throw new ForbiddenActionException("SALES cannot update verification tracks");
        Track t = find(trackId);
        Application app = scoped(t.getApplicationId(), user);
        ClientConfig cfg = config(app);
        requireActive(app);
        if (cfg.flowFor(t.getTrackType()) != null)
            throw new WorkflowException(t.getTrackType() + " is completed through its steps, not by hand");

        t.setStatus(status);
        t.setClearedAt(status == TrackStatus.CLEARED ? LocalDateTime.now() : null);
        trackRepo.save(t);

        if (status != TrackStatus.PENDING)
            record(app, status == TrackStatus.CLEARED ? HistoryAction.TRACK_CLEARED : HistoryAction.TRACK_FAILED,
                    t.getTrackType(), user);
        log.info("Track {} ({}) of application {} -> {} by {}",
                trackId, t.getTrackType(), t.getApplicationId(), status, user.username());
        return simpleView(t, cfg);
    }

    // ================= the outcome =================

    private void finish(Track t, Application app, TrackStepDef step, FormDef def,
                        Map<String, Object> data, CurrentUser user) {
        Object decision = data.get(step.decisionField());
        boolean cleared = decision != null && step.clearValues().contains(decision.toString());

        t.setStatus(cleared ? TrackStatus.CLEARED : TrackStatus.FAILED);
        t.setClearedAt(cleared ? LocalDateTime.now() : null);

        String reason = t.getTrackType() + ": " + decision;
        if (cleared) {
            // approved values (e.g. the valuation) only reach the application once the track clears
            List<String> changes = engine.applyBinds(def, data, app);
            if (!changes.isEmpty()) {
                appRepo.save(app);
                reason += " (" + String.join(", ", changes) + ")";
            }
        }
        record(app, cleared ? HistoryAction.TRACK_CLEARED : HistoryAction.TRACK_FAILED, reason, user);
    }

    // ================= building the view =================

    private TrackResponse view(Track t, Application app, ClientConfig cfg,
                               Map<String, FormSubmission> saved, CurrentUser user) {
        TrackFlowDef flow = cfg.flowFor(t.getTrackType());
        if (flow == null) return simpleView(t, cfg);

        // pre-fill sources: stage forms by their key, then this track's steps by their form key
        Map<String, Map<String, Object>> sources = new LinkedHashMap<>();
        saved.forEach((k, s) -> sources.put(k, engine.read(s.getData())));
        for (TrackStepDef st : flow.steps()) {
            FormSubmission s = saved.get(submissionKey(t, st));
            if (s != null) sources.put(st.form(), engine.read(s.getData()));
        }

        int cur = currentIndex(t, flow);
        boolean open = t.getStatus() == TrackStatus.PENDING && app.getStatus() == AppStatus.ACTIVE;

        List<FormView> steps = new ArrayList<>();
        for (int i = 0; i < flow.steps().size(); i++) {
            TrackStepDef st = flow.steps().get(i);
            FormDef def = cfg.forms().get(st.form());
            FormSubmission sub = saved.get(submissionKey(t, st));

            Map<String, Object> data = sub == null ? new LinkedHashMap<>() : engine.read(sub.getData());
            if (i <= cur) engine.prefill(def, data, app, sources);

            boolean editable = open && i == cur && st.role() == user.role();
            // what credit and operations found is not for sales; the progress is
            boolean hidden = !cfg.creditVisibleTo(user.role()) && st.role() != user.role();
            steps.add(new FormView(st.key(), st.title() != null ? st.title() : def.title(), t.getTrackType(),
                    st.role(), sub == null ? "NOT_STARTED" : sub.getStatus().name(), editable, def,
                    hidden ? Map.of() : data,
                    sub == null ? null : sub.getSubmittedBy(), sub == null ? null : sub.getSubmittedAt(),
                    List.of(), hidden ? "The details are visible to credit and operations" : null));
        }

        String title = flow.title() != null ? flow.title() : t.getTrackType();
        boolean pending = t.getStatus() == TrackStatus.PENDING;
        String currentStep = pending ? flow.steps().get(cur).key() : null;
        Role waitingOn = pending ? flow.steps().get(cur).role() : null;
        Sla sla = sla(t, cfg);
        return new TrackResponse(t.getId(), t.getTrackType(), title, t.getStatus(), t.getTriggeredBy(),
                t.getStartedAt(), t.getClearedAt(), true, currentStep, steps,
                waitingOn, sla.days(), sla.open(), sla.overdue(), sla.escalation());
    }

    private TrackResponse simpleView(Track t, ClientConfig cfg) {
        Sla sla = sla(t, cfg);
        return new TrackResponse(t.getId(), t.getTrackType(), t.getTrackType(), t.getStatus(), t.getTriggeredBy(),
                t.getStartedAt(), t.getClearedAt(), false, null, List.of(),
                null, sla.days(), sla.open(), sla.overdue(), sla.escalation());
    }

    // ================= R3: time limits and escalation =================

    public record Sla(Integer days, long open, boolean overdue, String escalation) {}

    /** Days open against the limit. Past the limit it goes to the owner; past twice the limit, to a manager. */
    public static Sla sla(Track t, ClientConfig cfg) {
        Integer limit = cfg.slaFor(t.getTrackType());
        LocalDateTime end = t.getClearedAt() != null ? t.getClearedAt() : LocalDateTime.now();
        long open = t.getStartedAt() == null ? 0 : Math.max(0, Duration.between(t.getStartedAt(), end).toDays());
        boolean overdue = limit != null && t.getStatus() == TrackStatus.PENDING && open > limit;
        String escalation = !overdue ? null : open > 2L * limit ? "MANAGER" : "OWNER";
        return new Sla(limit, open, overdue, escalation);
    }

    // ================= helpers =================

    /** Index of the open step. Tracks created before flows existed start at the first step. */
    private int currentIndex(Track t, TrackFlowDef flow) {
        if (t.getStatus() != TrackStatus.PENDING) return flow.steps().size() - 1;
        for (int i = 0; i < flow.steps().size(); i++)
            if (flow.steps().get(i).key().equals(t.getCurrentStep())) return i;
        return 0;
    }

    private static String submissionKey(Track t, TrackStepDef step) {
        return t.getTrackType() + "." + step.key();
    }

    private Map<String, FormSubmission> savedForms(Long appId) {
        return formRepo.findByApplicationId(appId).stream()
                .collect(Collectors.toMap(FormSubmission::getFormKey, Function.identity()));
    }

    private Track find(Long trackId) {
        return trackRepo.findById(trackId)
                .orElseThrow(() -> new NotFoundException("Track " + trackId + " not found"));
    }

    /** Also hides other clients' tracks: they come back as not found. */
    private Application scoped(Long appId, CurrentUser user) {
        return appRepo.findById(appId)
                .filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
    }

    private ClientConfig config(Application app) {
        return props.clients().get(app.getClientId().toLowerCase());
    }

    private void requireActive(Application app) {
        if (app.getStatus() != AppStatus.ACTIVE)
            throw new WorkflowException("Application is " + app.getStatus());
    }

    private void record(Application app, HistoryAction action, String reason, CurrentUser user) {
        StageHistory h = new StageHistory();
        h.setApplicationId(app.getId());
        h.setToStage(app.getCurrentStage());
        h.setAction(action);
        h.setReason(reason.length() <= 500 ? reason : reason.substring(0, 500));
        h.setActedBy(user.actor());
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }
}