package com.ram.los.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;

/**
 * What people who may not see credit results get instead. Sales runs these checks and needs a few
 * figures for the lead (score, total EMI, income), but not the customer's loans, defaults or payments.
 */
final class CreditPrivacy {

    private static final Map<IntegrationKind, List<String>> SHOWN = Map.of(
            IntegrationKind.BUREAU_PULL, List.of("score", "totalEmi"),
            IntegrationKind.ACCOUNT_AGGREGATOR, List.of("avgMonthlyCredit"),
            IntegrationKind.LOAN_RECORDS, List.of());

    private CreditPrivacy() {}

    static boolean restricted(IntegrationKind kind) {
        return SHOWN.containsKey(kind);
    }

    static Map<String, Object> response(IntegrationKind kind, Map<String, Object> full) {
        if (full == null) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        SHOWN.get(kind).forEach(k -> { if (full.containsKey(k)) out.put(k, full.get(k)); });
        return out;
    }

    static String summary(IntegrationStatus status) {
        return status == IntegrationStatus.SUCCESS ? "Received. The details are visible to credit" : "Did not go through. Try again";
    }

    /** An audit trail entry without the result: "Credit bureau (CIBIL) pull (SUCCESS)". */
    static String historyReason(String reason) {
        for (IntegrationKind k : SHOWN.keySet())
            if (reason != null && reason.startsWith(k.title() + " (")) return reason.split(": ", 2)[0];
        return reason;
    }
}
