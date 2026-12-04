package com.ram.los.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.entity.Application;
import com.ram.los.entity.StageHistory;
import com.ram.los.entity.Track;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.StageHistoryRepository;
import com.ram.los.repository.TrackRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class WorkflowService {

    private final ApplicationRepository appRepo;
    private final TrackRepository trackRepo;
    private final StageHistoryRepository historyRepo;
    private final LosProperties props;
    private final RuleEngine ruleEngine;

    // ---------- actions ----------

    @Transactional
    public Application create(Application app) {
        ClientConfig cfg = configFor(app.getClientId());
        String first = cfg.stages().get(0).name();
        app.setCurrentStage(first);
        app.setStatus("ACTIVE");
        Application saved = appRepo.save(app);
        log(saved.getId(), null, first, "CREATE", null, "SYSTEM");
        return saved;
    }

    @Transactional
    public Application move(Long id, String role) {
        Application app = find(id);
        ClientConfig cfg = configFor(app.getClientId());
        List<StageConfig> stages = cfg.stages();

        checkActive(app);
        int idx = indexOf(stages, app.getCurrentStage());
        checkOwner(stages.get(idx), role);
        if (idx == stages.size() - 1) throw bad("Already at final stage");

        String from = app.getCurrentStage();
        String next = stages.get(idx + 1).name();

        if (next.equals(cfg.gateStage())) checkTracksCleared(id);
        if (next.equals(cfg.trackStartStage())) createTracks(app, cfg);

        app.setCurrentStage(next);
        if (idx + 1 == stages.size() - 1) app.setStatus("COMPLETED");
        appRepo.save(app);
        log(id, from, next, "MOVE", null, role);
        return app;
    }

    @Transactional
    public Application sendBack(Long id, String toStage, String reason, String role) {
        if (reason == null || reason.isBlank()) throw bad("Reason is mandatory for send-back");

        Application app = find(id);
        List<StageConfig> stages = configFor(app.getClientId()).stages();

        checkActive(app);
        int current = indexOf(stages, app.getCurrentStage());
        checkOwner(stages.get(current), role);
        int target = indexOf(stages, toStage);
        if (target >= current) throw bad("Can only send back to an earlier stage");

        String from = app.getCurrentStage();
        app.setCurrentStage(toStage);
        appRepo.save(app);
        log(id, from, toStage, "SEND_BACK", reason, role);
        return app;
    }

    @Transactional
    public Track updateTrack(Long trackId, String status) {
        if (!Set.of("PENDING", "CLEARED", "FAILED").contains(status))
            throw bad("Status must be PENDING, CLEARED or FAILED");
        Track t = trackRepo.findById(trackId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Track not found"));
        t.setStatus(status);
        t.setClearedAt("CLEARED".equals(status) ? LocalDateTime.now() : null);
        return trackRepo.save(t);
    }

    // ---------- rules ----------

    private void checkActive(Application app) {
        if (!"ACTIVE".equals(app.getStatus()))
            throw bad("Application is " + app.getStatus());
    }

    private void checkOwner(StageConfig stage, String role) {
        if (!stage.role().equalsIgnoreCase(role))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Stage " + stage.name() + " is handled by " + stage.role());
    }

    private void checkTracksCleared(Long appId) {
        List<String> pending = trackRepo.findByApplicationId(appId).stream()
                .filter(t -> !"CLEARED".equals(t.getStatus()))
                .map(Track::getTrackType)
                .toList();
        if (!pending.isEmpty())
            throw bad("Cannot disburse. Pending tracks: " + pending);
    }

        private void createTracks(Application app, ClientConfig cfg) {
        Long appId = app.getId();
        if (!trackRepo.findByApplicationId(appId).isEmpty()) return; // already created
        for (String type : cfg.tracks()) saveTrack(appId, type, "DEFAULT");
        ruleEngine.fire(app, cfg.rules()).forEach((type, reason) -> {
            if (!cfg.tracks().contains(type)) saveTrack(appId, type, "RULE: " + reason);
        });
    }

    private void saveTrack(Long appId, String type, String trigger) {
        Track t = new Track();
        t.setApplicationId(appId);
        t.setTrackType(type);
        t.setStatus("PENDING");
        t.setTriggeredBy(trigger);
        t.setStartedAt(LocalDateTime.now());
        trackRepo.save(t);
    }

    // ---------- helpers ----------

    public ClientConfig configFor(String clientId) {
        if (clientId == null) throw bad("clientId is required");
        ClientConfig cfg = props.clients().get(clientId.toLowerCase());
        if (cfg == null) throw bad("Unknown client: " + clientId);
        return cfg;
    }

    private int indexOf(List<StageConfig> stages, String name) {
        for (int i = 0; i < stages.size(); i++)
            if (stages.get(i).name().equals(name)) return i;
        throw bad("Unknown stage: " + name);
    }

    private Application find(Long id) {
        return appRepo.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Application not found"));
    }

    private void log(Long appId, String from, String to, String action, String reason, String by) {
        StageHistory h = new StageHistory();
        h.setApplicationId(appId);
        h.setFromStage(from);
        h.setToStage(to);
        h.setAction(action);
        h.setReason(reason);
        h.setActedBy(by);
        h.setActedAt(LocalDateTime.now());
        historyRepo.save(h);
    }

    private ResponseStatusException bad(String msg) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
    }
}