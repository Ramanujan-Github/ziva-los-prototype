package com.ram.los.dto;

import java.time.LocalDateTime;
import java.util.List;

import com.ram.los.entity.Track;
import com.ram.los.enums.TrackStatus;

/**
 * A verification track. Tracks with a flow carry their steps (each a form);
 * tracks without one are cleared or failed by hand.
 */
public record TrackResponse(
        Long id, String trackType, String title, TrackStatus status, String triggeredBy,
        LocalDateTime startedAt, LocalDateTime clearedAt,
        boolean hasFlow, String currentStep, List<FormView> steps) {

    /** A track without a flow. */
    public static TrackResponse from(Track t) {
        return new TrackResponse(t.getId(), t.getTrackType(), t.getTrackType(), t.getStatus(),
                t.getTriggeredBy(), t.getStartedAt(), t.getClearedAt(), false, null, List.of());
    }
}