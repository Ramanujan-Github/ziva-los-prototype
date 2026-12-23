package com.ram.los.entity;

import java.time.LocalDateTime;

import com.ram.los.enums.CkycIdType;
import com.ram.los.enums.CkycStatus;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.Data;

/** One attempt to fetch a customer's details from CKYC, linked to the application it led to. */
@Entity
@Data
public class CkycSession {
    @Id
    @GeneratedValue
    private Long id;

    @Version
    private Long version;

    private String clientId;
    private Long applicationId;      // null until the lead is created
    private String startedBy;
    private String provider;

    @Enumerated(EnumType.STRING)
    private CkycIdType idType;

    private String searchPan;        // null when searched by CKYC number
    private String mobile;

    @Enumerated(EnumType.STRING)
    private CkycStatus status;

    private String message;
    private String reference;
    private String maskedNumber;
    private String maskedName;

    private LocalDateTime consentAt;
    private Integer otpSends;
    private Integer otpAttempts;

    private String recordData;       // JSON, only after the OTP is accepted
    private LocalDateTime createdAt;
    private LocalDateTime fetchedAt;
}
