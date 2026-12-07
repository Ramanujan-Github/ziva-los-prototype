package com.ram.los.controller;

import com.ram.los.dto.LoginRequest;
import com.ram.los.dto.LoginResponse;
import com.ram.los.entity.AppUser;
import com.ram.los.exception.AuthenticationFailedException;
import com.ram.los.repository.AppUserRepository;
import com.ram.los.security.CurrentUser;
import com.ram.los.security.JwtService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest req) {
        AppUser u = users.findByUsername(req.username().trim().toLowerCase())
                .filter(x -> passwordEncoder.matches(req.password(), x.getPasswordHash()))
                .orElseThrow(() -> new AuthenticationFailedException("Invalid username or password"));
        JwtService.Token t = jwtService.issue(u);
        return new LoginResponse(t.value(), t.expiresAt(), u.getUsername(),
                u.getFullName(), u.getRole(), u.getClientId());
    }

    @GetMapping("/me")
    public CurrentUser me(@AuthenticationPrincipal Jwt jwt) {
        return CurrentUser.from(jwt);
    }
}