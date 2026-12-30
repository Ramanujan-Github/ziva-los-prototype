package com.ram.los.dto;

import java.time.LocalDateTime;

import com.ram.los.entity.Consent;

/** 'status': VALID, EXPIRED or WITHDRAWN. */
public record ConsentView(Long id, String person, String title, String wording, LocalDateTime givenAt, LocalDateTime validUntil,
                          String recordedBy, String status, LocalDateTime withdrawnAt, String withdrawnBy) {

    public static ConsentView from(Consent c) {
        String status = c.getWithdrawnAt() != null ? "WITHDRAWN" : c.validAt(LocalDateTime.now()) ? "VALID" : "EXPIRED";
        return new ConsentView(c.getId(), c.getPerson(), c.getPurpose().title(), c.getWording(), c.getGivenAt(), c.getValidUntil(),
                c.getRecordedBy(), status, c.getWithdrawnAt(), c.getWithdrawnBy());
    }
}
