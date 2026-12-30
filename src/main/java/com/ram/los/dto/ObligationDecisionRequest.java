package com.ram.los.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 'counted': include the payment in FOIR. An explanation is needed either way. */
public record ObligationDecisionRequest(
        @NotBlank String key,
        @NotNull Boolean counted,
        @NotBlank @Size(max = 300) String explanation) {}
