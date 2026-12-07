package com.ram.los.dto;

import com.ram.los.config.LosProperties.DocRequirement;
import com.ram.los.entity.ApplicationDocument;
import com.ram.los.enums.DocStatus;

import java.time.LocalDateTime;

public record DocumentItem(
        String type, String label, DocStatus status, Long documentId,
        String fileName, String contentType, Long sizeBytes,
        String uploadedBy, LocalDateTime uploadedAt,
        String reviewedBy, LocalDateTime reviewedAt, String rejectionReason) {

    public static DocumentItem of(DocRequirement req, ApplicationDocument d) {
        if (d == null)
            return new DocumentItem(req.type(), req.label(), DocStatus.MISSING, null,
                    null, null, null, null, null, null, null, null);
        return new DocumentItem(req.type(), req.label(), d.getStatus(), d.getId(),
                d.getFileName(), d.getContentType(), d.getSizeBytes(),
                d.getUploadedBy(), d.getUploadedAt(),
                d.getReviewedBy(), d.getReviewedAt(), d.getRejectionReason());
    }
}