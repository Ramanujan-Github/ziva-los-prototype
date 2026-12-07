package com.ram.los.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.ram.los.config.LosProperties.RuleConfig;
import com.ram.los.entity.Application;

@Component
public class RuleEngine {

    public static final Set<String> SUPPORTED_FIELDS =
            Set.of("cibilScore", "employmentType", "loanAmount", "income");

    /** Returns track -> reason(s) for every rule that fires. */
    public Map<String, String> fire(Application app, List<RuleConfig> rules) {
        Map<String, String> result = new LinkedHashMap<>();
        if (rules == null) return result;
        for (RuleConfig r : rules) {
            if (matches(app, r)) {
                String reason = r.field() + " " + r.op() + " " + r.value();
                result.merge(r.track(), reason, (a, b) -> a + "; " + b);
            }
        }
        return result;
    }

    private boolean matches(Application app, RuleConfig r) {
        Object v = switch (r.field()) {
            case "cibilScore" -> app.getCibilScore();
            case "employmentType" -> app.getEmploymentType();
            case "loanAmount" -> app.getLoanAmount();
            case "income" -> app.getIncome();
            default -> throw new IllegalStateException("Unsupported rule field: " + r.field());
        };
        if (v == null) return false;
        return switch (r.op()) {
            case EQ -> v.toString().equalsIgnoreCase(r.value());
                        case LT -> new BigDecimal(v.toString()).compareTo(new BigDecimal(r.value())) < 0;
            case GT -> new BigDecimal(v.toString()).compareTo(new BigDecimal(r.value())) > 0;
        };
    }
}