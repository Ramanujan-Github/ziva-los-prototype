package com.ram.los.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.IntegrationView;
import com.ram.los.dto.RunCheckRequest;
import com.ram.los.enums.IntegrationKind;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.AccessLogService;
import com.ram.los.service.AutopilotService;
import com.ram.los.service.IntegrationService;
import com.ram.los.service.ObligationService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/applications/{id}/integrations")
@RequiredArgsConstructor
public class IntegrationController {

    private final IntegrationService integrations;
    private final AutopilotService autopilot;
    private final ObligationService obligations;
    private final AccessLogService accessLog;

    @GetMapping
    public List<IntegrationView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        List<IntegrationView> out = integrations.list(id, user);
        accessLog.file(id, user);
        return out;
    }

    /** Runs the check now. A check that doesn't pass still returns 200, with status FAILED. */
    @PostMapping("/{kind}")
    public IntegrationView run(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                               @PathVariable IntegrationKind kind,
                               @RequestBody(required = false) RunCheckRequest req) {
        CurrentUser user = CurrentUser.from(jwt);
        IntegrationView result = integrations.run(id, kind, req != null && req.consent(), user);
        obligations.refresh(id, user);
        autopilot.run(id, user);
        return result;
    }
}
