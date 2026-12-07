package com.ram.los.dto;

import java.math.BigDecimal;

public record CreditSummary(
        BigDecimal emi,
        BigDecimal foir,
        BigDecimal ltv,
        BigDecimal maxByFoir,
        BigDecimal maxByLtv,
        BigDecimal eligibleAmount,
        boolean withinFoir,
        boolean withinLtv,
        boolean requestEligible) {}