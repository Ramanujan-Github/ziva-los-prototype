package com.ram.los.dto;

import jakarta.validation.constraints.NotBlank;

/** 'consent': this co-applicant agreed just now to their own checks. */
public record CoApplicantCheckRequest(@NotBlank String pan, boolean consent) {}
