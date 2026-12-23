package com.ram.los.integration.mock;

import java.util.Map;

import org.springframework.stereotype.Component;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.integration.IntegrationContext;
import com.ram.los.integration.IntegrationResult;

/**
 * PAN check: is the PAN valid, and does the name on it match the applicant?
 * Without a name yet (quick start), only the PAN itself is checked.
 * Demo PANs: starting with INVLD → invalid; ending with Z → belongs to someone else;
 * ending with Y → not linked to Aadhaar.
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
        String nameOnPan = !valid ? null : pan.endsWith("Z") ? "RAJESH KUMAR VERMA"
                : applicant == null ? null : applicant.toUpperCase();
        boolean named = applicant != null;
        int match = valid && named ? nameMatch(applicant, nameOnPan) : 0;
        boolean ok = valid && (!named || match >= 80);

        String summary = !valid ? "PAN not found in the income tax records"
                : !named ? "Valid PAN"
                : ok ? "Valid PAN, name matches (" + match + "%)"
                : "Valid PAN, but it is in the name of " + nameOnPan + " (" + match + "% match)";

        Map<String, Object> response = new java.util.LinkedHashMap<>();
        response.put("panStatus", valid ? "VALID" : "INVALID");
        response.put("nameOnPan", nameOnPan);
        response.put("nameMatchPercent", named ? match : null);
        response.put("aadhaarLinked", valid && !pan.endsWith("Y"));
        response.put("category", valid && pan.length() > 3 && pan.charAt(3) == 'P' ? "INDIVIDUAL" : "OTHER");

        return new IntegrationResult(ok ? IntegrationStatus.SUCCESS : IntegrationStatus.FAILED, summary,
                named ? Map.of("pan", pan, "name", applicant) : Map.of("pan", pan), response, Map.of());
    }
}
