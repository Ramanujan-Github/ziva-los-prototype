package com.ram.los.security;

import com.ram.los.entity.AppUser;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

@Service
@RequiredArgsConstructor
public class JwtService {

    private final JwtEncoder encoder;

    @Value("${los.jwt.ttl-hours:8}")
    private long ttlHours;

    public record Token(String value, Instant expiresAt) {}

    public Token issue(AppUser user) {
        Instant now = Instant.now();
        Instant exp = now.plus(Duration.ofHours(ttlHours));
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("ziva-los")
                .subject(user.getUsername())
                .issuedAt(now)
                .expiresAt(exp)
                .claim("role", user.getRole().name())
                .claim("client", user.getClientId())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new Token(value, exp);
    }
}