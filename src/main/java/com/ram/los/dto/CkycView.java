package com.ram.los.dto;

import java.util.List;
import java.util.Map;

import com.ram.los.enums.CkycStatus;

/** A CKYC fetch as the lead entry screen needs it. */
public record CkycView(
        Long id, CkycStatus status, String message,
        String maskedNumber, String maskedName,
        int attemptsLeft, boolean canResend,
        Map<String, Object> record,            // null until FETCHED
        List<Long> existingApplications) {}    // this client's files with the same PAN
