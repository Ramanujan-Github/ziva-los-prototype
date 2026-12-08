package com.ram.los.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.config.LosProperties.ClientConfig;
import com.ram.los.config.LosProperties.StageConfig;
import com.ram.los.config.LosProperties.TrackFlowDef;
import com.ram.los.dto.ApplicationResponse;
import com.ram.los.dto.QueueItem;
import com.ram.los.entity.Application;
import com.ram.los.entity.Track;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.Role;
import com.ram.los.enums.TrackStatus;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.repository.TrackRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;

/** R3: the work queue, with "my turn" across stages and tracks, and overdue tracks. */
@Service
@RequiredArgsConstructor
public class QueueService {

    private final ApplicationRepository appRepo;
    private final TrackRepository trackRepo;
    private final LosProperties props;

    @Transactional(readOnly = true)
    public List<QueueItem> queue(CurrentUser user) {
        ClientConfig cfg = props.clients().get(user.clientId().toLowerCase());
        List<Application> apps = appRepo.findByClientIdOrderByIdAsc(user.clientId());
        if (apps.isEmpty()) return List.of();
        Map<Long, List<Track>> tracksByApp = trackRepo.findByApplicationIdIn(apps.stream().map(Application::getId).toList())
                .stream().collect(Collectors.groupingBy(Track::getApplicationId));

        List<QueueItem> out = new ArrayList<>();
        for (Application a : apps) {
            boolean active = a.getStatus() == AppStatus.ACTIVE;
            Role stageOwner = active ? ownerOf(cfg, a.getCurrentStage()) : null;

            List<Role> trackOwners = new ArrayList<>();
            int open = 0, overdue = 0;
            long maxOver = 0;
            for (Track t : tracksByApp.getOrDefault(a.getId(), List.of())) {
                if (t.getStatus() == TrackStatus.CLEARED) continue;
                open++;
                Role who = waitingOn(cfg, t);
                if (active && who != null && !trackOwners.contains(who)) trackOwners.add(who);
                TrackService.Sla sla = TrackService.sla(t, cfg);
                if (sla.overdue()) {
                    overdue++;
                    maxOver = Math.max(maxOver, sla.open() - sla.days());
                }
            }
            boolean myTurn = active && (stageOwner == user.role() || trackOwners.contains(user.role()));
            out.add(new QueueItem(ApplicationResponse.from(a), stageOwner, trackOwners, myTurn, open, overdue, maxOver));
        }
        return out;
    }

    private Role ownerOf(ClientConfig cfg, String stage) {
        return cfg.stages().stream().filter(s -> s.name().equals(stage)).map(StageConfig::role).findFirst().orElse(null);
    }

    /** Flow tracks: the role of the open step. Tracks without a flow: credit clears them. */
    private Role waitingOn(ClientConfig cfg, Track t) {
        if (t.getStatus() != TrackStatus.PENDING) return Role.CREDIT;          // failed: credit decides
        TrackFlowDef flow = cfg.flowFor(t.getTrackType());
        if (flow == null) return Role.CREDIT;
        return flow.steps().stream().filter(s -> s.key().equals(t.getCurrentStep()))
                .map(LosProperties.TrackStepDef::role).findFirst().orElse(flow.steps().get(0).role());
    }
}
