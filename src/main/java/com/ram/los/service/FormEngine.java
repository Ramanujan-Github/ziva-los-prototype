package com.ram.los.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import com.ram.los.config.LosProperties.Condition;
import com.ram.los.config.LosProperties.FieldDef;
import com.ram.los.config.LosProperties.FormDef;
import com.ram.los.config.LosProperties.SectionDef;
import com.ram.los.entity.Application;
import com.ram.los.enums.EmploymentType;
import com.ram.los.enums.FieldType;
import com.ram.los.enums.RuleOp;
import com.ram.los.exception.FormValidationException;

import lombok.RequiredArgsConstructor;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The form rules, with no knowledge of where a form is used.
 * Stage forms (FormService) and track step forms (TrackService) both run through this.
 */
@Component
@RequiredArgsConstructor
public class FormEngine {

    /** Application fields a form can write back to (enter once, reuse everywhere). */
    public static final Set<String> BINDABLE = Set.of(
            "applicantName", "employmentType", "income", "existingEmi",
            "propertyValue", "loanAmount", "tenureMonths", "cibilScore");

        /** Calculated values a form field can show with prefill: calc.<name>. FormService supplies them. */
    public static final Set<String> CALC_FIELDS = Set.of(
            "emi", "foirPercent", "ltvPercent", "maxByFoir", "maxByLtv", "eligibleAmount", "roi",
            "dedupeMatches", "dedupeIds", "changesSinceReview");

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PHONE = Pattern.compile("^[6-9][0-9]{9}$");
    private static final int MAX_TEXT = 2000;
    private static final int MAX_ITEMS = 50;
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private final JsonMapper json;

    // ================= JSON =================

    public Map<String, Object> read(String text) {
        return new LinkedHashMap<>(json.readValue(text, MAP));
    }

    public String write(Map<String, Object> data) {
        return json.writeValueAsString(data);
    }

    // ================= cleaning =================

    /** Keep only fields the form defines; trim text; turn blanks into nulls. */
    public Map<String, Object> sanitize(FormDef def, Map<String, Object> data) {
        Map<String, Object> src = data == null ? Map.of() : data;
        Map<String, Object> out = new LinkedHashMap<>();
        for (SectionDef s : def.sections()) {
            if (Boolean.TRUE.equals(s.repeat())) {
                List<Map<String, Object>> items = new ArrayList<>();
                int cap = s.maxItems() != null ? s.maxItems() : MAX_ITEMS;
                if (src.get(s.key()) instanceof List<?> list)
                    for (Object o : list) {
                        if (items.size() >= cap) break;
                        if (o instanceof Map<?, ?> m) items.add(pick(s.fields(), m));
                    }
                out.put(s.key(), items);
            } else {
                out.putAll(pick(s.fields(), src));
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

    // ================= validation =================

    /** Field errors keyed by field (repeat items as key[i].field). Empty means valid. */
    @SuppressWarnings("unchecked")
    public Map<String, String> validate(FormDef def, Map<String, Object> data, Application app) {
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
    public boolean conditionMet(Condition c, Map<String, Object> scope, Map<String, Object> root, Application app) {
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

    // ================= pre-filling =================

    /**
     * Fill empty fields from bound application values or from other forms.
     * 'sources' maps a form key to that form's saved values.
     */
    public void prefill(FormDef def, Map<String, Object> data, Application app,
                        Map<String, Map<String, Object>> sources) {
        for (SectionDef s : def.sections()) {
            if (Boolean.TRUE.equals(s.repeat())) continue;
            for (FieldDef f : s.fields()) {
                if (data.get(f.key()) != null) continue;
                                // an explicit prefill wins; a bound field otherwise shows the application's current value
                Object v = f.prefill() != null ? resolvePrefill(f.prefill(), app, sources) : null;
                if (v == null && f.bind() != null) v = appValue(app, f.bind());
                if (v != null) data.put(f.key(), v);
            }
        }
    }

        /**
     * Read-only fields are never taken from the user: they are cleared and filled again
     * from their source, so they always show current values (until the form is submitted).
     */
    public void refreshReadonly(FormDef def, Map<String, Object> data, Application app,
                                Map<String, Map<String, Object>> sources) {
        for (SectionDef s : def.sections()) {
            if (Boolean.TRUE.equals(s.repeat())) continue;
            for (FieldDef f : s.fields())
                if (Boolean.TRUE.equals(f.readonly())) data.remove(f.key());
        }
        prefill(def, data, app, sources);
    }


    /** The form with every field whose lockedFrom source has a value turned read-only. */
    public FormDef withLocks(FormDef def, Application app, Map<String, Map<String, Object>> sources) {
        List<SectionDef> sections = def.sections().stream().map(s -> new SectionDef(
                s.key(), s.title(), s.repeat(), s.minItems(), s.maxItems(), s.showIf(),
                s.fields().stream().map(f -> f.lockedFrom() != null
                        && resolvePrefill(f.lockedFrom(), app, sources) != null ? f.locked(f.lockedFrom()) : f)
                        .toList())).toList();
        return new FormDef(def.title(), sections);
    }

    private Object resolvePrefill(String expr, Application app, Map<String, Map<String, Object>> sources) {
        int dot = expr.indexOf('.');
        String source = expr.substring(0, dot);
        String field = expr.substring(dot + 1);
        if (source.equals("app")) return appValue(app, field);
        Map<String, Object> src = sources.get(source);
        return src == null ? null : src.get(field);
    }

    // ================= application binding =================

    public Object appValue(Application app, String key) {
        if (app == null) return null;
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

    /** Writes bound field values onto the application. Returns "field: old -> new" for each change. */
    public List<String> applyBinds(FormDef def, Map<String, Object> data, Application app) {
        List<String> changes = new ArrayList<>();
        for (SectionDef s : def.sections()) {
            if (Boolean.TRUE.equals(s.repeat())) continue;
            for (FieldDef f : s.fields()) {
                if (f.bind() == null || data.get(f.key()) == null) continue;
                if (!conditionMet(f.showIf(), data, data, app)) continue;
                try {
                    String change = setAppValue(app, f.bind(), data.get(f.key()));
                    if (change != null) changes.add(change);
                } catch (RuntimeException e) {
                    throw new FormValidationException(Map.of(f.key(), "Invalid value"));
                }
            }
        }
        return changes;
    }

    /** Sets one application field. Returns "field: old -> new", or null if nothing changed. */
    public String setAppValue(Application app, String key, Object v) {
        Object before = appValue(app, key);
        switch (key) {
            case "applicantName" -> app.setApplicantName(v.toString());
            case "employmentType" -> app.setEmploymentType(EmploymentType.valueOf(v.toString()));
            case "income" -> app.setIncome(money(v));
            case "existingEmi" -> app.setExistingEmi(money(v));
            case "propertyValue" -> app.setPropertyValue(money(v));
            case "loanAmount" -> app.setLoanAmount(money(v));
            case "tenureMonths" -> app.setTenureMonths(toNumber(v).intValueExact());
            case "cibilScore" -> app.setCibilScore(toNumber(v).intValueExact());
            default -> throw new IllegalArgumentException("Unknown application field: " + key);
        }
        Object after = appValue(app, key);
        return same(before, after) ? null : key + ": " + plain(before) + " -> " + plain(after);
    }

    // ================= helpers =================

        public static BigDecimal toNumber(Object v) {
        if (v == null) return null;
        try { return new BigDecimal(v.toString()); } catch (NumberFormatException e) { return null; }
    }

    private static BigDecimal money(Object v) {
        return toNumber(v).setScale(2, RoundingMode.HALF_UP);
    }

    /** Equal values: numbers compared by value (2500000 == 2500000.00), everything else as text. */
    public static boolean same(Object a, Object b) {
        if (a == null || b == null) return a == b;
        BigDecimal x = toNumber(a), y = toNumber(b);
        if (x != null && y != null) return x.compareTo(y) == 0;
        return a.toString().equals(b.toString());
    }

    private static String plain(Object v) {
        return v instanceof BigDecimal b ? b.toPlainString() : String.valueOf(v);
    }
}