package com.ram.los.integration;

import com.ram.los.enums.IntegrationKind;

/**
 * One outside service. A real vendor is a new implementation with its own provider name,
 * switched on per client in clients.yml: nothing else changes.
 */
public interface IntegrationProvider {
    IntegrationKind kind();

    /** e.g. "mock"; a real one might be "cibil" or "setu". */
    String provider();

    IntegrationResult call(IntegrationContext ctx);
}
