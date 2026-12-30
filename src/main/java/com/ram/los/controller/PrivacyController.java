package com.ram.los.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.AccessLogView;
import com.ram.los.dto.ConsentView;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.AccessLogService;
import com.ram.los.service.ConsentService;

import lombok.RequiredArgsConstructor;

/** What the customer agreed to, and who looked at their data. */
@RestController
@RequestMapping("/applications/{id}")
@RequiredArgsConstructor
public class PrivacyController {

    private final ConsentService consents;
    private final AccessLogService accessLog;

    @GetMapping("/consents")
    public List<ConsentView> consents(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return consents.list(id, CurrentUser.from(jwt));
    }

    @PostMapping("/consents/{consentId}/withdraw")
    public List<ConsentView> withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @PathVariable Long consentId) {
        return consents.withdraw(id, consentId, CurrentUser.from(jwt));
    }

    @GetMapping("/access-log")
    public List<AccessLogView> accessLog(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return accessLog.list(id, CurrentUser.from(jwt));
    }
}
