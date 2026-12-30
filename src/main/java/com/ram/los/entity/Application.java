package com.ram.los.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.ram.los.enums.AppStatus;
import com.ram.los.enums.EmploymentType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.Data;

@Entity
@Data
public class Application {
    @Id
    @GeneratedValue
    private Long id;

    @Version
    private Long version;

    private String clientId;
    private String applicantName;

    @Enumerated(EnumType.STRING)
    private EmploymentType employmentType;

        @Column(precision = 15, scale = 2)
    private BigDecimal income;

    @Column(precision = 15, scale = 2)
    private BigDecimal existingEmi;          // used for FOIR

    @Column(precision = 15, scale = 2)
    private BigDecimal declaredEmi;          // what the customer said; null if never asked

    @Column(precision = 15, scale = 2)
    private BigDecimal propertyValue;

    @Column(precision = 15, scale = 2)
    private BigDecimal loanAmount;
    private Integer tenureMonths;
    private Integer cibilScore;

    private String currentStage;

    @Enumerated(EnumType.STRING)
    private AppStatus status;

    @CreationTimestamp
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;
}