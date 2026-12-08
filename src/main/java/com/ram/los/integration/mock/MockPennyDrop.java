package com.ram.los.integration.mock;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;

/**
 * Penny drop: ₹1 is sent to the account to confirm it exists and whose it is.
 * Demo accounts: ending 0000 → account not found; ending 9999 → someone else's account.
 */
@Component
class MockPennyDrop extends MockProvider {

    @Override
    public IntegrationKind kind() {
        return IntegrationKind.PENNY_DROP;
    }

    @Override
    public IntegrationResult call(IntegrationContext ctx) {
        String account = ctx.require("application", "accountNumber", "bank account number in the Application form");
        String ifsc = ctx.require("application", "ifsc", "IFSC in the Application form");
        String applicant = ctx.app().getApplicantName();
        simulateLatency();

        boolean exists = !account.endsWith("0000");
        String holder = !exists ? null : account.endsWith("9999") ? "PRIYA SHARMA" : applicant.toUpperCase();
        int match = exists ? nameMatch(applicant, holder) : 0;
        boolean ok = exists && match >= 80;

        String masked = "XXXX" + account.substring(Math.max(0, account.length() - 4));
        String summary = !exists ? "Account " + masked + " not found at " + ifsc
                : ok ? "Account " + masked + " is active, holder name matches (" + match + "%)"
                : "Account " + masked + " belongs to " + holder + " (" + match + "% match)";

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("accountStatus", exists ? "ACTIVE" : "NOT_FOUND");
        response.put("holderName", holder);
        response.put("nameMatchPercent", match);
        response.put("ifsc", ifsc);

        return new IntegrationResult(ok ? IntegrationStatus.SUCCESS : IntegrationStatus.FAILED, summary,
                Map.of("account", masked, "ifsc", ifsc), response, Map.of());
    }
}
