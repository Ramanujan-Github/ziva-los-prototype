package com.ram.los.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.ram.los.enums.Role;
import com.ram.los.enums.TrackStatus;

/**
 * A verification track. Tracks with a flow carry their steps (each a form);
 * tracks without one are cleared or failed by hand. R3: how long it has been open
 * against its time limit, and who it has been escalated to.
 */
public record TrackResponse(
        Long id, String trackType, String title, TrackStatus status, String triggeredBy,
        LocalDateTime startedAt, LocalDateTime clearedAt,
        boolean hasFlow, String currentStep, List<FormView> steps,
        Role waitingOn,              // who must act next (flow tracks)
        Integer slaDays,             // allowed days; null = no limit
        long daysOpen,               // until cleared, or until now
        boolean overdue,
        String escalation) {}        // null, OWNER (past the limit) or MANAGER (past twice the limit)
