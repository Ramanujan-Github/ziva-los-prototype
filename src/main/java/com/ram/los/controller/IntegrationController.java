package com.ram.los.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.IntegrationView;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.IntegrationService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/applications/{id}/integrations")
@RequiredArgsConstructor
public class IntegrationController {

    private final IntegrationService integrations;

    @GetMapping
    public List<IntegrationView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return integrations.list(id, CurrentUser.from(jwt));
    }

    /** Runs the check now. A check that doesn't pass still returns 200, with status FAILED. */
    @PostMapping("/{kind}")
    public IntegrationView run(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                               @PathVariable IntegrationKind kind) {
        return integrations.run(id, kind, CurrentUser.from(jwt));
    }
}
