package com.ram.los.dto;

/**
 * The file's category, for the application page: the worst of the applicant and the co-applicants.
 * Null if the client doesn't rate risk. 'coApplicant': it comes from a co-applicant.
 */
public record RiskBadge(RiskView.Category category, boolean coApplicant) {}
