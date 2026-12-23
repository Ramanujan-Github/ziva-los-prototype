package com.ram.los.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record CkycDownloadRequest(
        @NotNull @Pattern(regexp = "[0-9]{6}", message = "Must be 6 digits") String otp) {}
