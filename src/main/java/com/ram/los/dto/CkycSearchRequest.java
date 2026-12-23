package com.ram.los.dto;

import com.ram.los.enums.CkycIdType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The format of idNumber depends on idType, so CkycService checks it. */
public record CkycSearchRequest(
        @NotNull CkycIdType idType,
        @NotBlank String idNumber,
        @NotNull @Pattern(regexp = "[6-9][0-9]{9}", message = "Must be a 10-digit mobile number") String mobile) {}
