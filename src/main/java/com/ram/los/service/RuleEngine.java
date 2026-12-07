package com.ram.los.service;

import com.ram.los.config.LosProperties.RuleConfig;
import com.ram.los.entity.Application;
import com.ram.los.enums.RuleOp;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class RuleEngine {

    public static final Set<String> SUPPORTED_FIELDS =
            Set.of("cibilScore", "employmentType", "loanAmount", "income");

    /** Returns track -> reason(s) for every rule that fires. */
    public Map<String, String> fire(Application app, List<RuleConfig> rules) {
        Map<String, String> result = new LinkedHashMap<>();
        if (rules == null) return result;
        for (RuleConfig r : rules) {
            if (matches(app, r.field(), r.op(), r.value())) {
                String reason = r.field() + " " + r.op() + " " + r.value();
                result.merge(r.track(), reason, (a, b) -> a + "; " + b);
            }
        }
        return result;
    }

    /** Evaluates one condition against an application. Missing values never match. */
    public boolean matches(Application app, String field, RuleOp op, String value) {
        Object v = switch (field) {
            case "cibilScore" -> app.getCibilScore();
            case "employmentType" -> app.getEmploymentType();
            case "loanAmount" -> app.getLoanAmount();
            case "income" -> app.getIncome();
            default -> throw new IllegalStateException("Unsupported field: " + field);
        };
        if (v == null) return false;
        return switch (op) {
            case EQ -> v.toString().equalsIgnoreCase(value);
            case LT -> new BigDecimal(v.toString()).compareTo(new BigDecimal(value)) < 0;
            case GT -> new BigDecimal(v.toString()).compareTo(new BigDecimal(value)) > 0;
        };
    }
}