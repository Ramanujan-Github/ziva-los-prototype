package com.ram.los.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.Customer360View;
import com.ram.los.dto.ObligationDecisionRequest;
import com.ram.los.dto.ObligationsView;
import com.ram.los.dto.RiskBadge;
import com.ram.los.enums.ViewedItem;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.AccessLogService;
import com.ram.los.service.AutopilotService;
import com.ram.los.service.Customer360Service;
import com.ram.los.service.ObligationService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** What credit sees about a customer: the obligations check and the 360 view. */
@RestController
@RequestMapping("/applications/{id}")
@RequiredArgsConstructor
public class CustomerController {

    private final ObligationService obligations;
    private final Customer360Service customer360;
    private final AutopilotService autopilot;
    private final AccessLogService accessLog;

    @GetMapping("/obligations")
    public ObligationsView obligations(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        ObligationsView out = obligations.view(id, user);
        accessLog.file(id, user);
        return out;
    }

    /** Count a payment or not, with the customer's explanation. */
    @PostMapping("/obligations/decisions")
    public ObligationsView decide(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                  @Valid @RequestBody ObligationDecisionRequest req) {
        CurrentUser user = CurrentUser.from(jwt);
        ObligationsView result = obligations.decide(id, req, user);
        autopilot.run(id, user);
        return result;
    }

    @GetMapping("/customer-360")
    public Customer360View customer360(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        Customer360View out = customer360.view(id, user);
        accessLog.viewed(id, ViewedItem.CUSTOMER_360, null, user);
        return out;
    }

    /** The risk category alone, for the application page. */
    @GetMapping("/risk")
    public RiskBadge risk(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        RiskBadge out = customer360.badge(id, user);
        accessLog.file(id, user);
        return out;
    }
}
