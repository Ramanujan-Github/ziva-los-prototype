package com.ram.los.integration.mock;

import java.util.Map;

import org.springframework.stereotype.Component;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;

/**
 * PAN check: is the PAN valid, and does the name on it match the applicant?
 * Demo PANs: starting with INVLD → invalid; ending with Z → belongs to someone else.
 */
@Component
class MockPanVerification extends MockProvider {

    @Override
    public IntegrationKind kind() {
        return IntegrationKind.PAN_VERIFY;
    }

    @Override
    public IntegrationResult call(IntegrationContext ctx) {
        String pan = ctx.require("lead", "pan", "PAN in the Lead form");
        String applicant = ctx.app().getApplicantName();
        simulateLatency();

        boolean valid = !pan.startsWith("INVLD");
        String nameOnPan = !valid ? null : pan.endsWith("Z") ? "RAJESH KUMAR VERMA" : applicant.toUpperCase();
        int match = valid ? nameMatch(applicant, nameOnPan) : 0;
        boolean ok = valid && match >= 80;

        String summary = !valid ? "PAN not found in the income tax records"
                : ok ? "Valid PAN, name matches (" + match + "%)"
                : "Valid PAN, but it is in the name of " + nameOnPan + " (" + match + "% match)";

        Map<String, Object> response = new java.util.LinkedHashMap<>();
        response.put("panStatus", valid ? "VALID" : "INVALID");
        response.put("nameOnPan", nameOnPan);
        response.put("nameMatchPercent", match);
        response.put("category", valid && pan.length() > 3 && pan.charAt(3) == 'P' ? "INDIVIDUAL" : "OTHER");

        return new IntegrationResult(ok ? IntegrationStatus.SUCCESS : IntegrationStatus.FAILED, summary,
                Map.of("pan", pan, "name", applicant), response, Map.of());
    }
}
