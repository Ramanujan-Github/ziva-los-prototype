package com.ram.los.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ram.los.config.LosProperties;
import com.ram.los.dto.AccessLogView;
import com.ram.los.entity.Application;
import com.ram.los.enums.ViewedItem;
import com.ram.los.exception.ForbiddenActionException;
import com.ram.los.exception.NotFoundException;
import com.ram.los.repository.AccessLogRepository;
import com.ram.los.repository.ApplicationRepository;
import com.ram.los.security.CurrentUser;

import lombok.RequiredArgsConstructor;

/** Who looked at a customer's data. If a view can't be logged the request fails, so there are no unlogged views. */
@Service
@RequiredArgsConstructor
public class AccessLogService {

    private static final long SLOT_SECONDS = 15 * 60;

    private final AccessLogRepository repo;
    private final ApplicationRepository appRepo;
    private final LosProperties props;

    /** Call after the user was found to be allowed, before the data is returned. */
    @Transactional
    public void viewed(Long appId, ViewedItem item, String detail, CurrentUser user) {
        LocalDateTime now = LocalDateTime.now();
        repo.insertOnce(appId, item.name(), detail == null ? "" : detail, user.actor(), now,
                now.toEpochSecond(ZoneOffset.UTC) / SLOT_SECONDS);
    }

    /** Has its own @Transactional: Spring ignores the one on viewed() when it is called from inside this class. */
    @Transactional
    public void file(Long appId, CurrentUser user) {
        viewed(appId, ViewedItem.FILE, null, user);
    }

    @Transactional(readOnly = true)
    public List<AccessLogView> list(Long appId, CurrentUser user) {
        Application app = appRepo.findById(appId).filter(a -> a.getClientId().equals(user.clientId()))
                .orElseThrow(() -> new NotFoundException("Application " + appId + " not found"));
        if (!props.clients().get(app.getClientId().toLowerCase()).creditVisibleTo(user.role()))
            throw new ForbiddenActionException("The access log is not visible to " + user.role());
        return repo.findTop100ByApplicationIdOrderByViewedAtDesc(appId).stream().map(AccessLogView::from).toList();
    }
}
