package com.ram.los.integration;

import java.util.Map;

import com.ram.los.enums.IntegrationStatus;

/**
 * What came back. 'appUpdates' are application fields the result sets
 * (e.g. the bureau score replaces the declared CIBIL score).
 */
public record IntegrationResult(
        IntegrationStatus status,
        String summary,
        Map<String, Object> request,
        Map<String, Object> response,
        Map<String, Object> appUpdates) {}
