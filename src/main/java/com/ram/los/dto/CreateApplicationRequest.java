package com.ram.los.dto;

import com.ram.los.enums.EmploymentType;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record CreateApplicationRequest(
        @NotBlank String clientId,
        @NotBlank @Size(max = 100) String applicantName,
        @NotNull EmploymentType employmentType,
        @NotNull @Positive Double income,
        @NotNull @PositiveOrZero Double existingEmi,
        @NotNull @Positive Double propertyValue,
        @NotNull @Positive Double loanAmount,
        @NotNull @Min(6) @Max(360) Integer tenureMonths,
        @NotNull @Min(300) @Max(900) Integer cibilScore) {}