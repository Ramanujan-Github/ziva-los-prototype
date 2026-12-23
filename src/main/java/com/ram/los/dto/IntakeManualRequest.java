package com.ram.los.dto;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 'originalsSeen': the officer checked the original documents. */
public record IntakeManualRequest(
        @NotBlank @Size(max = 200) String fullName,
        @NotNull @Past LocalDate dateOfBirth,
        @NotNull @Pattern(regexp = "MALE|FEMALE|OTHER", message = "Choose one") String gender,
        @NotBlank @Size(max = 500) String currentAddress,
        boolean originalsSeen) {}
