package com.ram.los.entity;

import java.time.LocalDateTime;

import com.ram.los.enums.IntegrationKind;
import com.ram.los.enums.IntegrationStatus;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Data;

@Entity
@Data
public class IntegrationCall {
    @Id
    @GeneratedValue
    private Long id;

    private Long applicationId;

    @Enumerated(EnumType.STRING)
    private IntegrationKind kind;

    private String provider;

    @Enumerated(EnumType.STRING)
    private IntegrationStatus status;

    private String summary;
    private String request;      // JSON
    private String response;     // JSON
    private Integer durationMs;
    private String calledBy;
    private LocalDateTime calledAt;
}
