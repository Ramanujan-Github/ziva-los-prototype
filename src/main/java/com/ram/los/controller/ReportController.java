package com.ram.los.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.SendBackReport;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.ReportService;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reports;

    @GetMapping("/reports/send-backs")
    public SendBackReport sendBacks(@AuthenticationPrincipal Jwt jwt) {
        return reports.sendBacks(CurrentUser.from(jwt));
    }
}
