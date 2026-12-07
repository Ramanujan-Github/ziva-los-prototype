package com.ram.los.security;

import com.ram.los.enums.Role;
import org.springframework.security.oauth2.jwt.Jwt;

public record CurrentUser(String username, Role role, String clientId) {

    public static CurrentUser from(Jwt jwt) {
        return new CurrentUser(
                jwt.getSubject(),
                Role.valueOf(jwt.getClaimAsString("role")),
                jwt.getClaimAsString("client"));
    }

    /** How this user appears in the audit trail. */
    public String actor() {
        return username + " [" + role + "]";
    }
}