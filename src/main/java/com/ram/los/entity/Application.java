package com.ram.los.entity;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Data
public class Application {
    @Id
    @GeneratedValue
    private Long id;
    private String clientId;
    private String applicantName;
    private String employmentType;
    private Double income;
    private Double existingEmi;
    private Double propertyValue;
    private Double loanAmount;
    private Integer tenureMonths;
    private Integer cibilScore;
    private String currentStage;
    private String status;
}