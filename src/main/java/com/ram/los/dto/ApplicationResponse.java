package com.ram.los.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.ram.los.entity.Application;
import com.ram.los.enums.AppStatus;
import com.ram.los.enums.EmploymentType;

public record ApplicationResponse(
        Long id, Long version, String clientId, String applicantName,
                EmploymentType employmentType, BigDecimal income, BigDecimal existingEmi,
        BigDecimal propertyValue, BigDecimal loanAmount, Integer tenureMonths, Integer cibilScore,
        String currentStage, AppStatus status, LocalDateTime createdAt, LocalDateTime updatedAt) {

    public static ApplicationResponse from(Application a) {
        return new ApplicationResponse(
                a.getId(), a.getVersion(), a.getClientId(), a.getApplicantName(),
                a.getEmploymentType(), a.getIncome(), a.getExistingEmi(),
                a.getPropertyValue(), a.getLoanAmount(), a.getTenureMonths(), a.getCibilScore(),
                a.getCurrentStage(), a.getStatus(), a.getCreatedAt(), a.getUpdatedAt());
    }
}