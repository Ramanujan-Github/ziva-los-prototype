package com.ram.los.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import com.ram.los.enums.IdentitySource;

/** A quick start as the screen needs it. */
public record IntakeView(
        Long id, String pan, String mobile, BigDecimal loanAmount,
        Check panCheck,
        List<Step> steps, IdentitySource currentStep,      // null once the identity is known
        String message,
        CkycView ckyc, boolean digilockerOtpSent,
        IdentitySource identitySource, Map<String, Object> identity,
        boolean creditReportOffered, Check creditReport,
        boolean bankStatementsOffered, Check bankStatements,
        List<Long> existingApplications) {

    /** One identity source: DONE, FAILED (with the reason), CURRENT, or WAITING. */
    public record Step(IdentitySource source, String title, String state, String note) {}

    /** The result of an outside check. */
    public record Check(boolean passed, String summary, Map<String, Object> response) {}
}
