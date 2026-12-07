package com.ram.los.dto;

import com.ram.los.enums.Role;

import java.time.Instant;

public record LoginResponse(String token, Instant expiresAt, String username,
                            String fullName, Role role, String clientId) {}