package com.ram.los.dto;

import java.time.LocalDateTime;
import java.util.Map;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;
import com.ram.los.enums.Role;

/** An integration on a file: who can run it, whether it's needed now, and its latest result. */
public record IntegrationView(
        IntegrationKind kind, String title, String provider,
        String fromStage, Role role, String requiredBy,
        boolean canRun,
        boolean requiredNow,           // the current stage can't be left until this has passed
        IntegrationStatus lastStatus, String lastSummary,
        String lastCalledBy, LocalDateTime lastCalledAt, Integer lastDurationMs,
        Map<String, Object> lastResponse,
        int calls,
        boolean askConsent) {}         // the customer has to agree before it can run
