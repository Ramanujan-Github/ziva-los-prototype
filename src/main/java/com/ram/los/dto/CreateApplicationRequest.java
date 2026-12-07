package com.ram.los.dto;

import com.ram.los.enums.EmploymentType;
import jakarta.validation.constraints.*;

public record CreateApplicationRequest(
        @NotBlank @Size(max = 100) String applicantName,
        @NotNull EmploymentType employmentType,
        @NotNull @Positive Double income,
        @NotNull @PositiveOrZero Double existingEmi,
        @NotNull @Positive Double propertyValue,
        @NotNull @Positive Double loanAmount,
        @NotNull @Min(6) @Max(360) Integer tenureMonths,
        @NotNull @Min(300) @Max(900) Integer cibilScore) {}