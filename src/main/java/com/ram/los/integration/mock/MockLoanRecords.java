package com.ram.los.integration.mock;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;

/**
 * The lender's own loan records (the LMS), looked up by PAN: is this an existing customer, and how did they repay?
 * Demo PANs: ending with E → repaid an earlier loan on time; M → was late on one;
 * S → an earlier loan went bad and the property was seized. Anyone else is new.
 */
@Component
class MockLoanRecords extends MockProvider {

    @Override
    public IntegrationKind kind() {
        return IntegrationKind.LOAN_RECORDS;
    }

    @Override
    public IntegrationResult call(IntegrationContext ctx) {
        String pan = ctx.require("lead", "pan", "PAN in the Lead form");
        String lender = ctx.app().getClientId();
        simulateLatency();

        List<Map<String, Object>> loans = switch (pan.charAt(pan.length() - 1)) {
            case 'E' -> List.of(loan(lender, "CLOSED", "STANDARD", 0, months(24), false));
            case 'M' -> List.of(loan(lender, "ACTIVE", "STANDARD", 0, months(24, 0, 0, 0, 45, 32), false));
            case 'S' -> List.of(loan(lender, "CLOSED", "LOSS", 0, neverPaid(), true));
            default -> List.of();
        };

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("pan", pan);
        response.put("existingCustomer", !loans.isEmpty());
        response.put("loans", loans);
        String summary = loans.isEmpty() ? "New customer: no earlier loans"
                : "Existing customer: " + loans.size() + " earlier loan(s)";
        return new IntegrationResult(IntegrationStatus.SUCCESS, summary, Map.of("pan", pan), response, Map.of());
    }

    private static Map<String, Object> loan(String lender, String status, String classification, int dpd,
                                            List<Integer> history, boolean seized) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lender", lender);
        m.put("type", "HOME_LOAN");
        m.put("status", status);
        m.put("classification", classification);
        m.put("dpd", dpd);
        m.put("history", history);
        m.put("seized", seized);
        return m;
    }
}
