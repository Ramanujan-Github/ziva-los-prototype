package com.ram.los.dto;

import java.math.BigDecimal;

import com.ram.los.enums.EmploymentType;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * The review screen. 'cibilScore' is needed only if the credit report wasn't fetched;
 * 'newAddress' only if the customer has moved from the fetched address.
 */
public record IntakeCreateRequest(
        @NotNull EmploymentType employmentType,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal income,
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal existingEmi,
        @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal declaredEmi,   // asked before the report is fetched
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal propertyValue,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal loanAmount,
        @NotNull @Min(6) @Max(360) Integer tenureMonths,
        @Min(300) @Max(900) Integer cibilScore,
        @NotNull Boolean addressIsCurrent,
        @Size(max = 500) String newAddress) {}
