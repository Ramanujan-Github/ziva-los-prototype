package com.ram.los.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReasonRequest(
        String toStage,                         // only used by send-back
        @NotBlank @Size(max = 500) String reason) {}