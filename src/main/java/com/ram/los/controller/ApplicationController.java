package com.ram.los.controller;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.*;
import com.ram.los.entity.Application;
import com.ram.los.enums.TrackStatus;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.CreditCalc;
import com.ram.los.service.WorkflowService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class ApplicationController {

    private final WorkflowService workflow;
    private final CreditCalc creditCalc;

    @PostMapping("/applications")
    @ResponseStatus(HttpStatus.CREATED)
    public ApplicationResponse create(@AuthenticationPrincipal Jwt jwt,
                                      @Valid @RequestBody CreateApplicationRequest req) {
        return ApplicationResponse.from(workflow.create(req, CurrentUser.from(jwt)));
    }

    @GetMapping("/applications")
    public List<ApplicationResponse> all(@AuthenticationPrincipal Jwt jwt) {
        return workflow.listApplications(CurrentUser.from(jwt)).stream()
                .map(ApplicationResponse::from).toList();
    }

    @GetMapping("/applications/{id}")
    public ApplicationResponse one(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return ApplicationResponse.from(workflow.getApplication(id, CurrentUser.from(jwt)));
    }

    @PostMapping("/applications/{id}/move")
    public ApplicationResponse move(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return ApplicationResponse.from(workflow.move(id, CurrentUser.from(jwt)));
    }

    @PostMapping("/applications/{id}/send-back")
    public ApplicationResponse sendBack(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                        @Valid @RequestBody ReasonRequest req) {
        return ApplicationResponse.from(
                workflow.sendBack(id, req.toStage(), req.reason(), CurrentUser.from(jwt)));
    }

    @PostMapping("/applications/{id}/reject")
    public ApplicationResponse reject(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                      @Valid @RequestBody ReasonRequest req) {
        return ApplicationResponse.from(workflow.reject(id, req.reason(), CurrentUser.from(jwt)));
    }

    @GetMapping("/applications/{id}/tracks")
    public List<TrackResponse> tracks(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return workflow.getTracks(id, CurrentUser.from(jwt)).stream().map(TrackResponse::from).toList();
    }

    @GetMapping("/applications/{id}/history")
    public List<HistoryResponse> history(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return workflow.getHistory(id, CurrentUser.from(jwt)).stream().map(HistoryResponse::from).toList();
    }

    @GetMapping("/applications/{id}/credit")
    public CreditSummary credit(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        Application a = workflow.getApplication(id, user);
        ClientConfig cfg = workflow.configFor(a.getClientId());
        if (!cfg.creditVisibleTo(user.role()))
            throw new ForbiddenActionException("Credit assessment is not visible to " + user.role());
        return creditCalc.summarize(a, cfg);
    }

    @PatchMapping("/tracks/{trackId}")
    public TrackResponse updateTrack(@AuthenticationPrincipal Jwt jwt, @PathVariable Long trackId,
                                     @RequestParam TrackStatus status) {
        return TrackResponse.from(workflow.updateTrack(trackId, status, CurrentUser.from(jwt)));
    }

    /** The logged-in user's own client configuration. */
    @GetMapping("/clients/me")
    public ClientConfig myClient(@AuthenticationPrincipal Jwt jwt) {
        return workflow.configFor(CurrentUser.from(jwt).clientId());
    }
}