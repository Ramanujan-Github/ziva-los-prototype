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

import com.ram.los.dto.CoApplicantCheckRequest;
import com.ram.los.dto.CoApplicantView;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.AccessLogService;
import com.ram.los.service.AutopilotService;
import com.ram.los.service.CoApplicantService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/applications/{id}/co-applicants")
@RequiredArgsConstructor
public class CoApplicantController {

    private final CoApplicantService coApplicants;
    private final AutopilotService autopilot;
    private final AccessLogService accessLog;

    @GetMapping
    public List<CoApplicantView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        List<CoApplicantView> out = coApplicants.list(id, user);
        accessLog.file(id, user);
        return out;
    }

    /** Runs every check on one co-applicant. The PAN is in the body, so it doesn't end up in web server logs. */
    @PostMapping("/check")
    public List<CoApplicantView> check(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                       @Valid @RequestBody CoApplicantCheckRequest req) {
        CurrentUser user = CurrentUser.from(jwt);
        List<CoApplicantView> out = coApplicants.check(id, req.pan(), req.consent(), user);
        autopilot.run(id, user);
        return out;
    }
}
