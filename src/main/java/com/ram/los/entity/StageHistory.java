package com.ram.los.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Entity;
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
    private String action;      // CREATE, MOVE, SEND_BACK
    private String reason;
    private String actedBy;
    private LocalDateTime actedAt;
}