package com.ram.los.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.ApplicationResponse;
import com.ram.los.dto.CkycDownloadRequest;
import com.ram.los.dto.CkycOtpRequest;
import com.ram.los.dto.EligibilityView;
import com.ram.los.dto.IntakeCreateRequest;
import com.ram.los.dto.IntakeEligibilityRequest;
import com.ram.los.dto.IntakeManualRequest;
import com.ram.los.dto.IntakeQrRequest;
import com.ram.los.dto.IntakeSkipRequest;
import com.ram.los.dto.IntakeStartRequest;
import com.ram.los.dto.IntakeView;
import com.ram.los.entity.Application;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.IntakeService;
import com.ram.los.service.ObligationService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** Quick start: a lead from PAN, mobile and loan amount. A source that doesn't work is a 200 with the next step. */
@RestController
@RequestMapping("/intake")
@RequiredArgsConstructor
public class IntakeController {

    private final IntakeService intake;
    private final ObligationService obligations;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IntakeView start(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody IntakeStartRequest req) {
        return intake.start(req, CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/ckyc/otp")
    public IntakeView ckycOtp(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @RequestBody CkycOtpRequest req) {
        return intake.ckycOtp(id, req.consent(), CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/ckyc/fetch")
    public IntakeView ckycFetch(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                @Valid @RequestBody CkycDownloadRequest req) {
        return intake.ckycFetch(id, req.otp(), CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/digilocker/otp")
    public IntakeView digilockerOtp(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @RequestBody CkycOtpRequest req) {
        return intake.digilockerOtp(id, req.consent(), CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/digilocker/fetch")
    public IntakeView digilockerFetch(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                      @Valid @RequestBody CkycDownloadRequest req) {
        return intake.digilockerFetch(id, req.otp(), CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/aadhaar-qr")
    public IntakeView aadhaarQr(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                @Valid @RequestBody IntakeQrRequest req) {
        return intake.aadhaarQr(id, req, CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/manual")
    public IntakeView manual(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                             @Valid @RequestBody IntakeManualRequest req) {
        return intake.manual(id, req, CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/skip")
    public IntakeView skip(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                           @Valid @RequestBody IntakeSkipRequest req) {
        return intake.skip(id, req.source(), CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/credit-report")
    public IntakeView creditReport(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @RequestBody CkycOtpRequest req) {
        return intake.creditReport(id, req.consent(), CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/bank-statements")
    public IntakeView bankStatements(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @RequestBody CkycOtpRequest req) {
        return intake.bankStatements(id, req.consent(), CurrentUser.from(jwt));
    }

    /** An early indication from the figures on the review screen. Nothing is saved. */
    @PostMapping("/{id}/eligibility")
    public EligibilityView eligibility(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                       @Valid @RequestBody IntakeEligibilityRequest req) {
        return intake.eligibility(id, req, CurrentUser.from(jwt));
    }

    @PostMapping("/{id}/application")
    @ResponseStatus(HttpStatus.CREATED)
    public ApplicationResponse create(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                      @Valid @RequestBody IntakeCreateRequest req) {
        CurrentUser user = CurrentUser.from(jwt);
        Application app = intake.create(id, req, user);
        obligations.refresh(app.getId(), user);
        return ApplicationResponse.from(app);
    }
}
