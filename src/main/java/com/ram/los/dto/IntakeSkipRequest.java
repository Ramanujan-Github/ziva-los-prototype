package com.ram.los.dto;

import com.ram.los.enums.IdentitySource;

import jakarta.validation.constraints.NotNull;

public record IntakeSkipRequest(@NotNull IdentitySource source) {}
