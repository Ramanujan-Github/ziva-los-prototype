package com.ram.los.dto;

import java.time.LocalDateTime;

/** A co-applicant and whether they were checked. Results are only in the 360 view. */
public record CoApplicantView(String name, String relationship, String pan, Status status, String note,
                              String checkedBy, LocalDateTime checkedAt, boolean canRun, boolean askConsent) {

    public enum Status { NOT_CHECKED, CHECKED, FAILED }
}
