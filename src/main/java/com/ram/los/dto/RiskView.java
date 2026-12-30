package com.ram.los.dto;

import java.util.List;

/** How risky the customer's repayment record is, why, and the accounts it was read from. */
public record RiskView(Category category, Boolean existingCustomer, List<Reason> reasons,
                       List<String> toCheck, List<Account> accounts) {

    /** NO_HISTORY: never borrowed, which is not the same as high risk. INCOMPLETE: something wasn't fetched yet. */
    public enum Category { HIGH, MEDIUM, LOW, NO_HISTORY, INCOMPLETE }

    public record Reason(Category level, String text) {}

    /**
     * One loan or card. 'own': from our loan records, not the credit report. 'classification': STANDARD, SMA,
     * SUBSTANDARD, DOUBTFUL or LOSS (the last three are NPA). 'history': days late per month, latest first.
     */
    public record Account(String lender, String type, boolean own, String status, String classification,
                          int daysOverdue, List<Integer> history, boolean legalCase, boolean wilfulDefault,
                          boolean seized) {

        public boolean npa() {
            return List.of("SUBSTANDARD", "DOUBTFUL", "LOSS").contains(classification);
        }

        /** The most days late in the last 'months' months. */
        public int worst(int months) {
            return Math.max(daysOverdue, history.stream().limit(months).mapToInt(Integer::intValue).max().orElse(0));
        }
    }
}
