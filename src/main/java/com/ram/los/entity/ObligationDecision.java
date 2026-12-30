package com.ram.los.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.Data;

/** An officer's decision on one line of the obligations check, with the customer's explanation. */
@Entity
@Data
public class ObligationDecision {
    @Id
    @GeneratedValue
    private Long id;

    @Version
    private Long version;

    private Long applicationId;
    private String lineKey;
    private Boolean counted;
    private String explanation;
    private String decidedBy;
    private LocalDateTime decidedAt;
}
