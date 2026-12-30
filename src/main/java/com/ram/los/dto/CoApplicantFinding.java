package com.ram.los.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * What the checks say about a co-applicant, for credit. 'risk' and the figures are null until they are checked.
 * 'unexplained': regular payments in their bank statements that are not on their credit report.
 */
public record CoApplicantFinding(String name, String relationship, boolean checked, RiskView risk,
                                 BigDecimal income, BigDecimal emis, List<String> unexplained) {}
