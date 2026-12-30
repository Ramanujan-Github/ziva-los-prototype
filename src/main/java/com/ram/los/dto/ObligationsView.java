package com.ram.los.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import com.ram.los.service.ObligationMatcher.Basis;
import com.ram.los.service.ObligationMatcher.Seen;

/** The customer's monthly obligations from three sources: declared, credit report, bank statements. */
public record ObligationsView(
        boolean reportFetched, boolean bankFetched,
        BigDecimal declared,              // null if it was never asked
        BigDecimal onReport, BigDecimal inBank,
        BigDecimal counted,               // used for FOIR
        int openQuestions, boolean canDecide,
        List<Item> items) {

    /** 'counted' is null until an officer decides on a payment that is not on the credit report. */
    public record Item(String key, String name, String type, BigDecimal pending, BigDecimal monthly,
                       Basis basis, int daysOverdue, Seen seen, Boolean counted,
                       String explanation, String decidedBy, LocalDateTime decidedAt) {}
}
