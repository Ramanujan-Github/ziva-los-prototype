package com.ram.los.controller;

import com.ram.los.dto.FormView;
import com.ram.los.dto.SaveFormRequest;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.AccessLogService;
import com.ram.los.service.AutopilotService;
import com.ram.los.service.FormService;
import com.ram.los.service.ObligationService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class FormController {

    private final FormService forms;
    private final AutopilotService autopilot;
    private final ObligationService obligations;
    private final AccessLogService accessLog;

    @GetMapping("/applications/{id}/forms")
    public List<FormView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        List<FormView> out = forms.forms(id, user);
        accessLog.file(id, user);
        return out;
    }

    @PutMapping("/applications/{id}/forms/{key}")
    public FormView save(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                         @PathVariable String key, @RequestBody SaveFormRequest req) {
        CurrentUser user = CurrentUser.from(jwt);
        FormView saved = forms.save(id, key, req.data(), req.submit(), user);
        if (req.submit()) {
            obligations.refresh(id, user);
            autopilot.run(id, user);
        }
        return saved;
    }
}