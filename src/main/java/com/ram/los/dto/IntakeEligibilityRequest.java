package com.ram.los.dto;

import java.math.BigDecimal;

import com.ram.los.enums.EmploymentType;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/** The figures on the review screen, checked before the lead is created. */
public record IntakeEligibilityRequest(
        @NotNull EmploymentType employmentType,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal income,
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal existingEmi,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal propertyValue,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal loanAmount,
        @NotNull @Min(6) @Max(360) Integer tenureMonths,
        @NotNull @Min(300) @Max(900) Integer cibilScore) {}
