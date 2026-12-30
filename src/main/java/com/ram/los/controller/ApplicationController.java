package com.ram.los.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.ApplicationResponse;
import com.ram.los.dto.CreateApplicationRequest;
import com.ram.los.dto.CreditSummary;
import com.ram.los.dto.HistoryResponse;
import com.ram.los.dto.NextStepView;
import com.ram.los.dto.QueueItem;
import com.ram.los.dto.ReasonRequest;
import com.ram.los.dto.TrackResponse;
import com.ram.los.entity.Application;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.AccessLogService;
import com.ram.los.service.AutopilotService;
import com.ram.los.service.CreditCalc;
import com.ram.los.service.QueueService;
import com.ram.los.service.TrackService;
import com.ram.los.service.WorkflowService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class ApplicationController {

    private final WorkflowService workflow;
    private final AutopilotService autopilot;
    private final CreditCalc creditCalc;
    private final TrackService trackService;
    private final QueueService queueService;
    private final AccessLogService accessLog;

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

    /** R3: every file with who it is waiting on and its overdue tracks. */
    @GetMapping("/applications/queue")
    public List<QueueItem> queue(@AuthenticationPrincipal Jwt jwt) {
        return queueService.queue(CurrentUser.from(jwt));
    }

    @GetMapping("/applications/{id}")
    public ApplicationResponse one(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        ApplicationResponse out = ApplicationResponse.from(workflow.getApplication(id, user));
        accessLog.file(id, user);
        return out;
    }

    @PostMapping("/applications/{id}/move")
    public ApplicationResponse move(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        workflow.move(id, user);
        autopilot.run(id, user);
        return ApplicationResponse.from(workflow.getApplication(id, user));
    }

    @PostMapping("/applications/{id}/send-back")
    public ApplicationResponse sendBack(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                        @Valid @RequestBody ReasonRequest req) {
        return ApplicationResponse.from(
                workflow.sendBack(id, req.toStage(), req.reason(), req.category(), CurrentUser.from(jwt)));
    }

    @PostMapping("/applications/{id}/reject")
    public ApplicationResponse reject(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                      @Valid @RequestBody ReasonRequest req) {
        return ApplicationResponse.from(workflow.reject(id, req.reason(), CurrentUser.from(jwt)));
    }

    /** What the file is waiting for, and whether it will move on by itself. */
    @GetMapping("/applications/{id}/next")
    public NextStepView next(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return autopilot.next(id, CurrentUser.from(jwt));
    }

    @GetMapping("/applications/{id}/tracks")
    public List<TrackResponse> tracks(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        List<TrackResponse> out = trackService.list(id, user);
        accessLog.file(id, user);
        return out;
    }

    @GetMapping("/applications/{id}/history")
    public List<HistoryResponse> history(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        List<HistoryResponse> out = workflow.getHistory(id, user).stream().map(HistoryResponse::from).toList();
        accessLog.file(id, user);
        return out;
    }

    @GetMapping("/applications/{id}/credit")
    public CreditSummary credit(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        CurrentUser user = CurrentUser.from(jwt);
        Application a = workflow.getApplication(id, user);
        ClientConfig cfg = workflow.configFor(a.getClientId());
        if (!cfg.creditVisibleTo(user.role()))
            throw new ForbiddenActionException("Credit assessment is not visible to " + user.role());
        CreditSummary out = creditCalc.summarize(a, cfg);
        accessLog.file(id, user);
        return out;
    }

    /** The logged-in user's own client configuration. */
    @GetMapping("/clients/me")
    public ClientConfig myClient(@AuthenticationPrincipal Jwt jwt) {
        return workflow.configFor(CurrentUser.from(jwt).clientId());
    }
}