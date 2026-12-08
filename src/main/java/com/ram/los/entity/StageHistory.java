package com.ram.los.entity;

import java.time.LocalDateTime;

import com.ram.los.enums.HistoryAction;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Data;

@Entity
@Data
public class StageHistory {
    @Id
    @GeneratedValue
    private Long id;
    private Long applicationId;
    private String fromStage;
    private String toStage;

    @Enumerated(EnumType.STRING)
    private HistoryAction action;

    private String reason;
    private String category;     // send-back reason category (R7)
    private String actedBy;
    private LocalDateTime actedAt;
}