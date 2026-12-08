package com.ram.los.entity;

import java.time.LocalDateTime;

import com.ram.los.enums.TrackStatus;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.Data;

@Entity
@Data
public class Track {
    @Id
    @GeneratedValue
    private Long id;

    @Version
    private Long version;

    private Long applicationId;
    private String trackType;

    @Enumerated(EnumType.STRING)
    private TrackStatus status;

    private String triggeredBy;
    private String currentStep;      // key of the open step, for tracks that have a flow
    private LocalDateTime startedAt;
    private LocalDateTime clearedAt;
}