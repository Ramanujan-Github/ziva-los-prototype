package com.ram.los.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.CkycDownloadRequest;
import com.ram.los.dto.CkycOtpRequest;
import com.ram.los.dto.CkycSearchRequest;
import com.ram.los.dto.CkycView;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.CkycService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * Lead entry from CKYC. "Not found", "service down" and "wrong OTP" are normal outcomes:
 * they return 200 with a status, and the screen offers manual entry.
 */
@RestController
@RequestMapping("/ckyc")
@RequiredArgsConstructor
public class CkycController {

    private final CkycService ckyc;

    @PostMapping("/search")
    public CkycView search(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CkycSearchRequest req) {
        return ckyc.search(req, CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/otp")
    public CkycView sendOtp(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                            @RequestBody CkycOtpRequest req) {
        return ckyc.sendOtp(id, req.consent(), CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/download")
    public CkycView download(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                             @Valid @RequestBody CkycDownloadRequest req) {
        return ckyc.download(id, req.otp(), CurrentUser.from(jwt));
    }
}
