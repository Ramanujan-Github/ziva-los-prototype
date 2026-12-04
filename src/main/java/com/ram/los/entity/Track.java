package com.ram.los.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Data;

@Entity
@Data
public class Track {
    @Id
    @GeneratedValue
    private Long id;
    private Long applicationId;
    private String trackType;   // CAM, RCU, CREDIT_VERIF, LEGAL
    private String status;      // PENDING, CLEARED, FAILED
    private LocalDateTime startedAt;
    private LocalDateTime clearedAt;
    private String triggeredBy;  // "DEFAULT" or "RULE: cibilScore LT 650"
}