package com.ram.los.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/** All a quick start needs. 'consent': the customer agrees to the PAN check and CKYC search. */
public record IntakeStartRequest(
        @NotNull @Pattern(regexp = "[A-Z]{5}[0-9]{4}[A-Z]", message = "Must be a PAN, e.g. ABCPK1234F") String pan,
        @NotNull @Pattern(regexp = "[6-9][0-9]{9}", message = "Must be a 10-digit mobile number") String mobile,
        @NotNull @Positive @Digits(integer = 13, fraction = 2) BigDecimal loanAmount,
        boolean consent) {}
