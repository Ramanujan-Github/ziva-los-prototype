package com.ram.los.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.ram.los.enums.IdentitySource;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.Data;

/** A quick start in progress: what was typed, what was fetched, and which sources were tried. */
@Entity
@Data
public class LeadIntake {
    @Id
    @GeneratedValue
    private Long id;

    @Version
    private Long version;

    private String clientId;
    private String startedBy;
    private Long applicationId;          // null until the lead is created

    private String pan;
    private String mobile;

    @Column(precision = 15, scale = 2)
    private BigDecimal loanAmount;

    private Long ckycId;
    private String digilockerRef;
    private Integer digilockerAttempts;

    @Enumerated(EnumType.STRING)
    private IdentitySource identitySource;   // null until one source has worked
    private String identityData;             // JSON
    private LocalDateTime identityAt;

    private String outcomes;                 // JSON: source -> why it didn't work
    private String panResult;                // JSON of each check's result
    private String bureauResult;
    private String bankResult;

    private LocalDateTime createdAt;
}
