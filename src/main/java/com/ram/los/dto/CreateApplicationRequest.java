package com.ram.los.dto;

import com.ram.los.enums.EmploymentType;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record CreateApplicationRequest(
        @NotBlank @Size(max = 200) String applicantName,
        @NotNull EmploymentType employmentType,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal income,
        @NotNull @PositiveOrZero @Digits(integer = 13, fraction = 2) BigDecimal existingEmi,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal propertyValue,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal loanAmount,
        @NotNull @Min(6) @Max(360) Integer tenureMonths,
        @NotNull @Min(300) @Max(900) Integer cibilScore,
        Long ckycId) {}                // the CKYC fetch this lead came from, if any