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
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.ram.los.dto.CreditSummary;
import com.ram.los.dto.SendBackRequest;
import com.ram.los.entity.Application;
import com.ram.los.entity.StageHistory;
import com.ram.los.entity.Track;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.repository.TrackRepository;
import com.ram.los.service.CreditCalc;
import com.ram.los.service.WorkflowService;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class ApplicationController {

    private final WorkflowService workflow;
    private final ApplicationRepository appRepo;
    private final TrackRepository trackRepo;
    private final StageHistoryRepository historyRepo;
    private final CreditCalc creditCalc;

    @PostMapping("/applications")
    public Application create(@RequestBody Application app) {
        return workflow.create(app);
    }

    @GetMapping("/applications")
    public List<Application> all() {
        return appRepo.findAll();
    }

    @GetMapping("/applications/{id}")
    public Application one(@PathVariable Long id) {
        return appRepo.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found"));
    }

    @PostMapping("/applications/{id}/move")
    public Application move(@PathVariable Long id, @RequestHeader("X-Role") String role) {
        return workflow.move(id, role);
    }

    @PostMapping("/applications/{id}/send-back")
    public Application sendBack(@PathVariable Long id,
                                @RequestHeader("X-Role") String role,
                                @RequestBody SendBackRequest req) {
        return workflow.sendBack(id, req.toStage(), req.reason(), role);
    }

    @GetMapping("/applications/{id}/tracks")
    public List<Track> tracks(@PathVariable Long id) {
        return trackRepo.findByApplicationId(id);
    }

    @GetMapping("/applications/{id}/history")
    public List<StageHistory> history(@PathVariable Long id) {
        return historyRepo.findByApplicationIdOrderByActedAtAsc(id);
    }
        @GetMapping("/applications/{id}/credit")
    public CreditSummary credit(@PathVariable Long id) {
        Application a = one(id);
        return creditCalc.summarize(a, workflow.configFor(a.getClientId()));
    }

    @PatchMapping("/tracks/{trackId}")
    public Track updateTrack(@PathVariable Long trackId, @RequestParam String status) {
        return workflow.updateTrack(trackId, status);
    }
}