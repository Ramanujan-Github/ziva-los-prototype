package com.ram.los.dto;

import java.time.LocalDateTime;

import com.ram.los.entity.Track;
import com.ram.los.enums.TrackStatus;

public record TrackResponse(Long id, String trackType, TrackStatus status, String triggeredBy,
                            LocalDateTime startedAt, LocalDateTime clearedAt) {
    public static TrackResponse from(Track t) {
        return new TrackResponse(t.getId(), t.getTrackType(), t.getStatus(),
                t.getTriggeredBy(), t.getStartedAt(), t.getClearedAt());
    }
}