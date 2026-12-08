package com.ram.los.service;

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
import com.ram.los.config.LosProperties.FormDef;
import com.ram.los.config.LosProperties.StageConfig;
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
        Map<String, Map<String, Object>> sources = dataByKey(saved);

        List<FormView> out = new ArrayList<>();
        for (int i = 0; i <= current; i++) {
            StageConfig s = stages.get(i);
            if (s.form() != null) out.add(view(app, cfg, s, saved, sources, i == current, user));
        }
        return out;
    }

    /** Saved values of every stage form of an application, by form key (used for pre-filling elsewhere). */
    @Transactional(readOnly = true)
    public Map<String, Map<String, Object>> savedData(Long appId) {
        return dataByKey(savedForms(appId));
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

        FormDef def = cfg.forms().get(formKey);
        Map<String, Object> clean = engine.sanitize(def, data);

        if (submit) {
            Map<String, String> errors = engine.validate(def, clean, app);
            if (!errors.isEmpty()) throw new FormValidationException(errors);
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
        return view(app, cfg, stage, saved, dataByKey(saved), true, user);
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
        FormDef def = cfg.forms().get(stage.form());
        FormSubmission sub = saved.get(stage.form());
        Map<String, Object> data = sub == null ? new LinkedHashMap<>() : engine.read(sub.getData());
        engine.prefill(def, data, app, sources);

        boolean editable = isCurrent && app.getStatus() == AppStatus.ACTIVE && stage.role() == user.role();
        return new FormView(stage.form(), def.title(), stage.name(), stage.role(),
                sub == null ? "NOT_STARTED" : sub.getStatus().name(), editable, def, data,
                sub == null ? null : sub.getSubmittedBy(), sub == null ? null : sub.getSubmittedAt());
    }

    // ================= helpers =================

    private Map<String, FormSubmission> savedForms(Long appId) {
        return repo.findByApplicationId(appId).stream()
                .collect(Collectors.toMap(FormSubmission::getFormKey, Function.identity()));
    }

    private Map<String, Map<String, Object>> dataByKey(Map<String, FormSubmission> saved) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        saved.forEach((k, s) -> out.put(k, engine.read(s.getData())));
        return out;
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