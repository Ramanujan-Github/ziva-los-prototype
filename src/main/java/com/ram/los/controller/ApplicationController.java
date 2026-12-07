package com.ram.los.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.dto.ApplicationResponse;
import com.ram.los.dto.CreateApplicationRequest;
import com.ram.los.dto.CreditSummary;
import com.ram.los.dto.HistoryResponse;
import com.ram.los.dto.ReasonRequest;
import com.ram.los.dto.TrackResponse;
import com.ram.los.entity.Application;
import com.ram.los.enums.Role;
import com.ram.los.enums.TrackStatus;
import com.ram.los.service.CreditCalc;
import com.ram.los.service.WorkflowService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class ApplicationController {

    private final WorkflowService workflow;
    private final CreditCalc creditCalc;

    @PostMapping("/applications")
    @ResponseStatus(HttpStatus.CREATED)
    public ApplicationResponse create(@Valid @RequestBody CreateApplicationRequest req) {
        return ApplicationResponse.from(workflow.create(req));
    }

    @GetMapping("/applications")
    public List<ApplicationResponse> all() {
        return workflow.listApplications().stream().map(ApplicationResponse::from).toList();
    }

    @GetMapping("/applications/{id}")
    public ApplicationResponse one(@PathVariable Long id) {
        return ApplicationResponse.from(workflow.getApplication(id));
    }

    @PostMapping("/applications/{id}/move")
    public ApplicationResponse move(@PathVariable Long id, @RequestHeader("X-Role") Role role) {
        return ApplicationResponse.from(workflow.move(id, role));
    }

    @PostMapping("/applications/{id}/send-back")
    public ApplicationResponse sendBack(@PathVariable Long id,
                                        @RequestHeader("X-Role") Role role,
                                        @Valid @RequestBody ReasonRequest req) {
        return ApplicationResponse.from(workflow.sendBack(id, req.toStage(), req.reason(), role));
    }

    @PostMapping("/applications/{id}/reject")
    public ApplicationResponse reject(@PathVariable Long id,
                                      @RequestHeader("X-Role") Role role,
                                      @Valid @RequestBody ReasonRequest req) {
        return ApplicationResponse.from(workflow.reject(id, req.reason(), role));
    }

    @GetMapping("/applications/{id}/tracks")
    public List<TrackResponse> tracks(@PathVariable Long id) {
        return workflow.getTracks(id).stream().map(TrackResponse::from).toList();
    }

    @GetMapping("/applications/{id}/history")
    public List<HistoryResponse> history(@PathVariable Long id) {
        return workflow.getHistory(id).stream().map(HistoryResponse::from).toList();
    }

    @GetMapping("/applications/{id}/credit")
    public CreditSummary credit(@PathVariable Long id) {
        Application a = workflow.getApplication(id);
        return creditCalc.summarize(a, workflow.configFor(a.getClientId()));
    }

    @PatchMapping("/tracks/{trackId}")
    public TrackResponse updateTrack(@PathVariable Long trackId, @RequestParam TrackStatus status) {
        return TrackResponse.from(workflow.updateTrack(trackId, status));
    }

    @GetMapping("/clients/{clientId}")
    public ClientConfig client(@PathVariable String clientId) {
        return workflow.configFor(clientId);
    }
}