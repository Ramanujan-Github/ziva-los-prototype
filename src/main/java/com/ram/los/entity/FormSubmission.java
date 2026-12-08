package com.ram.los.entity;

import com.ram.los.enums.FormStatus;
import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "form_submission")
@Data
public class FormSubmission {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "form_submission_seq")
    @SequenceGenerator(name = "form_submission_seq", sequenceName = "form_submission_seq", allocationSize = 50)
    private Long id;

    @Version
    private Long version;

    private Long applicationId;
    private String formKey;

    @Column(columnDefinition = "text")
    private String data;            // JSON

    @Enumerated(EnumType.STRING)
    private FormStatus status;

    private String updatedBy;
    private LocalDateTime updatedAt;
    private String submittedBy;
    private LocalDateTime submittedAt;
}