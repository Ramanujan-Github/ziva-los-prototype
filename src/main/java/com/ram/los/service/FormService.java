package com.ram.los.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.Condition;
import com.ram.los.config.LosProperties.FieldDef;
import com.ram.los.config.LosProperties.FormDef;
import com.ram.los.config.LosProperties.SectionDef;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.dto.FormView;
import com.ram.los.entity.Application;
import com.ram.los.entity.FormSubmission;
import com.ram.los.entity.StageHistory;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.EmploymentType;
import com.ram.los.enums.FieldType;
import com.ram.los.enums.FormStatus;
import com.ram.los.enums.HistoryAction;
import com.ram.los.enums.RuleOp;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Service
@RequiredArgsConstructor
public class FormService {

    /** Application fields a form can write back to (enter once, reuse everywhere). */
    public static final Set<String> BINDABLE = Set.of(
            "applicantName", "employmentType", "income", "existingEmi",
            "propertyValue", "loanAmount", "tenureMonths", "cibilScore");

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^[6-9][0-9]{9}$");
    private static final int MAX_TEXT = 2000;
    private static final int MAX_ITEMS = 50;
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final FormSubmissionRepository repo;
    private final ApplicationRepository appRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final JsonMapper json;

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

        List<FormView> out = new ArrayList<>();
        for (int i = 0; i <= current; i++) {
            StageConfig s = stages.get(i);
            if (s.form() != null) out.add(view(app, cfg, s, saved, i == current, user));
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

        FormDef def = cfg.forms().get(formKey);
        Map<String, Object> clean = sanitize(def, data == null ? Map.of() : data);

        if (submit) {
            Map<String, String> errors = validate(def, clean, app);
            if (!errors.isEmpty()) throw new FormValidationException(errors);
        }

        LocalDateTime now = LocalDateTime.now();
        FormSubmission sub = repo.findByApplicationIdAndFormKey(appId, formKey).orElseGet(FormSubmission::new);
        sub.setApplicationId(appId);
        sub.setFormKey(formKey);
        sub.setData(json.writeValueAsString(clean));
        sub.setStatus(submit ? FormStatus.SUBMITTED : FormStatus.DRAFT);
        sub.setUpdatedBy(user.actor());
        sub.setUpdatedAt(now);

        if (submit) {
            sub.setSubmittedBy(user.actor());
            sub.setSubmittedAt(now);
            applyBinds(def, clean, app);
            appRepo.save(app);
            record(app, def.title(), user);
            log.info("Form {} submitted for application {} by {}", formKey, appId, user.username());
        }
        repo.save(sub);

        return view(app, cfg, stage, savedForms(appId), true, user);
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

    private FormView view(Application app, ClientConfig cfg, StageConfig stage,
                          Map<String, FormSubmission> saved, boolean isCurrent, CurrentUser user) {
        FormDef def = cfg.forms().get(stage.form());
        FormSubmission sub = saved.get(stage.form());
        Map<String, Object> data = sub == null ? new LinkedHashMap<>() : read(sub.getData());
        prefill(def, data, app, saved);

        boolean editable = isCurrent && app.getStatus() == AppStatus.ACTIVE && stage.role() == user.role();
        return new FormView(stage.form(), def.title(), stage.name(), stage.role(),
                sub == null ? "NOT_STARTED" : sub.getStatus().name(), editable, def, data,
                sub == null ? null : sub.getSubmittedBy(), sub == null ? null : sub.getSubmittedAt());
    }

    /** Fill empty fields from bound application values or from earlier forms. */
    private void prefill(FormDef def, Map<String, Object> data, Application app, Map<String, FormSubmission> saved) {
        for (SectionDef s : def.sections()) {
            if (Boolean.TRUE.equals(s.repeat())) continue;
            for (FieldDef f : s.fields()) {
                if (data.get(f.key()) != null) continue;
                Object v = f.bind() != null ? appValue(app, f.bind())
                        : f.prefill() != null ? resolvePrefill(f.prefill(), app, saved) : null;
                if (v != null) data.put(f.key(), v);
            }
        }
    }

    private Object resolvePrefill(String expr, Application app, Map<String, FormSubmission> saved) {
        int dot = expr.indexOf('.');
        String source = expr.substring(0, dot);
        String field = expr.substring(dot + 1);
        if (source.equals("app")) return appValue(app, field);
        FormSubmission sub = saved.get(source);
        return sub == null ? null : read(sub.getData()).get(field);
    }

    // ================= cleaning and validation =================

    /** Keep only fields the form defines; trim text; turn blanks into nulls. */
    private Map<String, Object> sanitize(FormDef def, Map<String, Object> data) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (SectionDef s : def.sections()) {
            if (Boolean.TRUE.equals(s.repeat())) {
                List<Map<String, Object>> items = new ArrayList<>();
                int cap = s.maxItems() != null ? s.maxItems() : MAX_ITEMS;
                if (data.get(s.key()) instanceof List<?> list)
                    for (Object o : list) {
                        if (items.size() >= cap) break;
                        if (o instanceof Map<?, ?> m) items.add(pick(s.fields(), m));
                    }
                out.put(s.key(), items);
            } else {
                out.putAll(pick(s.fields(), data));
            }
        }
        return out;
    }

    private Map<String, Object> pick(List<FieldDef> fields, Map<?, ?> src) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (FieldDef f : fields) {
            Object v = src.get(f.key());
            if (v instanceof String str) v = str.isBlank() ? null : str.trim();
            if (v != null) out.put(f.key(), v);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> validate(FormDef def, Map<String, Object> data, Application app) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (SectionDef s : def.sections()) {
            if (!conditionMet(s.showIf(), data, data, app)) continue;
            if (Boolean.TRUE.equals(s.repeat())) {
                List<Map<String, Object>> items = (List<Map<String, Object>>) data.getOrDefault(s.key(), List.of());
                if (s.minItems() != null && items.size() < s.minItems())
                    errors.put(s.key(), "At least " + s.minItems() + " required");
                if (s.maxItems() != null && items.size() > s.maxItems())
                    errors.put(s.key(), "At most " + s.maxItems() + " allowed");
                for (int i = 0; i < items.size(); i++)
                    validateFields(s.fields(), items.get(i), data, app, s.key() + "[" + i + "].", errors);
            } else {
                validateFields(s.fields(), data, data, app, "", errors);
            }
        }
        return errors;
    }

    private void validateFields(List<FieldDef> fields, Map<String, Object> scope, Map<String, Object> root,
                                Application app, String prefix, Map<String, String> errors) {
        for (FieldDef f : fields) {
            if (!conditionMet(f.showIf(), scope, root, app)) continue;
            Object v = scope.get(f.key());
            if (v == null) {
                if (Boolean.TRUE.equals(f.required())) errors.put(prefix + f.key(), "Required");
                continue;
            }
            String problem = check(f, v);
            if (problem != null) errors.put(prefix + f.key(), problem);
        }
    }

    private String check(FieldDef f, Object v) {
        String s = v.toString();
        switch (f.type()) {
            case NUMBER, MONEY -> {
                BigDecimal n = toNumber(v);
                if (n == null) return "Must be a number";
                if (f.type() == FieldType.MONEY && n.stripTrailingZeros().scale() > 2) return "At most 2 decimal places";
                if (f.min() != null && n.compareTo(f.min()) < 0) return "Must be at least " + f.min().toPlainString();
                if (f.max() != null && n.compareTo(f.max()) > 0) return "Must be at most " + f.max().toPlainString();
            }
            case DATE -> {
                try { LocalDate.parse(s); } catch (DateTimeParseException e) { return "Must be a date (YYYY-MM-DD)"; }
            }
            case SELECT -> {
                if (f.options() == null || !f.options().contains(s)) return "Not a valid option";
            }
            case BOOLEAN -> {
                if (!(v instanceof Boolean)) return "Must be yes or no";
            }
            case EMAIL -> {
                if (!EMAIL.matcher(s).matches()) return "Not a valid email";
            }
            case PHONE -> {
                if (!PHONE.matcher(s).matches()) return "Must be a 10-digit mobile number";
            }
            case TEXT, TEXTAREA -> {
                if (s.length() > MAX_TEXT) return "Too long";
            }
        }
        if (f.pattern() != null && !s.matches(f.pattern())) return "Invalid format";
        if (f.requiredValue() != null && !s.equalsIgnoreCase(f.requiredValue())) return "Must be " + f.requiredValue();
        return null;
    }

    /** Show-if: looks in the current item, then the whole form, then the application. */
    private boolean conditionMet(Condition c, Map<String, Object> scope, Map<String, Object> root, Application app) {
        if (c == null) return true;
        Object v = scope.containsKey(c.field()) ? scope.get(c.field())
                : root.containsKey(c.field()) ? root.get(c.field())
                : appValue(app, c.field());
        if (v == null) return false;
        if (c.op() == RuleOp.EQ) return v.toString().equalsIgnoreCase(c.value());
        BigDecimal a = toNumber(v), b = toNumber(c.value());
        if (a == null || b == null) return false;
        return c.op() == RuleOp.LT ? a.compareTo(b) < 0 : a.compareTo(b) > 0;
    }

    // ================= application binding =================

    private Object appValue(Application app, String key) {
        return switch (key) {
            case "applicantName" -> app.getApplicantName();
            case "employmentType" -> app.getEmploymentType() == null ? null : app.getEmploymentType().name();
            case "income" -> app.getIncome();
            case "existingEmi" -> app.getExistingEmi();
            case "propertyValue" -> app.getPropertyValue();
            case "loanAmount" -> app.getLoanAmount();
            case "tenureMonths" -> app.getTenureMonths();
            case "cibilScore" -> app.getCibilScore();
            default -> null;
        };
    }

    private void applyBinds(FormDef def, Map<String, Object> data, Application app) {
        for (SectionDef s : def.sections()) {
            if (Boolean.TRUE.equals(s.repeat())) continue;
            for (FieldDef f : s.fields()) {
                if (f.bind() == null || data.get(f.key()) == null) continue;
                Object v = data.get(f.key());
                try {
                    switch (f.bind()) {
                        case "applicantName" -> app.setApplicantName(v.toString());
                        case "employmentType" -> app.setEmploymentType(EmploymentType.valueOf(v.toString()));
                        case "income" -> app.setIncome(money(v));
                        case "existingEmi" -> app.setExistingEmi(money(v));
                        case "propertyValue" -> app.setPropertyValue(money(v));
                        case "loanAmount" -> app.setLoanAmount(money(v));
                        case "tenureMonths" -> app.setTenureMonths(toNumber(v).intValueExact());
                        case "cibilScore" -> app.setCibilScore(toNumber(v).intValueExact());
                        default -> { }
                    }
                } catch (RuntimeException e) {
                    throw new FormValidationException(Map.of(f.key(), "Invalid value"));
                }
            }
        }
    }

    // ================= helpers =================

    private static BigDecimal toNumber(Object v) {
        if (v == null) return null;
        try { return new BigDecimal(v.toString()); } catch (NumberFormatException e) { return null; }
    }

    private static BigDecimal money(Object v) {
        return toNumber(v).setScale(2, RoundingMode.HALF_UP);
    }

    private Map<String, Object> read(String text) {
        return new LinkedHashMap<>(json.readValue(text, MAP));
    }

    private Map<String, FormSubmission> savedForms(Long appId) {
        return repo.findByApplicationId(appId).stream()
                .collect(Collectors.toMap(FormSubmission::getFormKey, Function.identity()));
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