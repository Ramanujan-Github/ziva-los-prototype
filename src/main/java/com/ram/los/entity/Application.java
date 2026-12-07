package com.ram.los.entity;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.ram.los.enums.AppStatus;
import com.ram.los.enums.EmploymentType;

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

    private Double income;
    private Double existingEmi;
    private Double propertyValue;
    private Double loanAmount;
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