package com.ram.los.entity;

import com.ram.los.enums.DocStatus;
import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "document")
@Data
public class ApplicationDocument {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "document_seq")
    @SequenceGenerator(name = "document_seq", sequenceName = "document_seq", allocationSize = 50)
    private Long id;

    @Version
    private Long version;

    private Long applicationId;
    private String docType;
    private String fileName;
    private String contentType;
    private Long sizeBytes;
    private String sha256;

    @Enumerated(EnumType.STRING)
    private DocStatus status;

    private String rejectionReason;
    private String uploadedBy;
    private LocalDateTime uploadedAt;
    private String reviewedBy;
    private LocalDateTime reviewedAt;
}