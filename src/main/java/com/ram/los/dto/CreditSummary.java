package com.ram.los.dto;

public record CreditSummary(
        double emi,
        double foir,
        double ltv,
        double maxByFoir,
        double maxByLtv,
        double eligibleAmount,
        boolean withinFoir,
        boolean withinLtv,
        boolean requestEligible) {}