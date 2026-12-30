package com.ram.los.entity;

import java.time.LocalDateTime;

import com.ram.los.enums.ConsentPurpose;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.Data;

/** One consent a customer gave: for what, in which words, until when, and who recorded it. */
@Entity
@Data
public class Consent {
    @Id
    @GeneratedValue
    private Long id;

    @Version
    private Long version;

    private String clientId;
    private String sourceRef;            // e.g. intake:12, ckyc:7 or application:5
    private Long applicationId;          // null until the lead is created
    private String person;               // a co-applicant's name, or null for the applicant

    @Enumerated(EnumType.STRING)
    private ConsentPurpose purpose;
    private String wording;

    private LocalDateTime givenAt;
    private LocalDateTime validUntil;
    private String recordedBy;
    private LocalDateTime withdrawnAt;
    private String withdrawnBy;

    public boolean validAt(LocalDateTime when) {
        return withdrawnAt == null && validUntil.isAfter(when);
    }
}
