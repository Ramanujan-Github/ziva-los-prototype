package com.ram.los.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import lombok.Data;

/** One run of the checks on a co-applicant. */
@Entity
@Data
public class CoApplicantCheck {
    @Id
    @GeneratedValue
    private Long id;
    private Long applicationId;
    private String pan;
    private String name;
    private Boolean passed;
    private String note;                 // why it didn't pass
    private String results;              // JSON: report, bank, own
    private String checkedBy;
    private LocalDateTime checkedAt;
}
