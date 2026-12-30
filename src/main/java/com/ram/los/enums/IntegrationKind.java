package com.ram.los.enums;

/** Outside services the LOS calls. 'source' is the name forms use to pre-fill from the latest result. */
public enum IntegrationKind {
    PAN_VERIFY("PAN verification", "pan"),
    BUREAU_PULL("Credit bureau (CIBIL) pull", "bureau"),
    PENNY_DROP("Bank account check (penny drop)", "pennyDrop"),
    ACCOUNT_AGGREGATOR("Bank statements (Account Aggregator)", "aa"),
    LOAN_RECORDS("Own loan records (LMS)", "lms");

    private final String title;
    private final String source;

    IntegrationKind(String title, String source) {
        this.title = title;
        this.source = source;
    }

    public String title() { return title; }
    public String source() { return source; }

    /** Credit and bank data: the customer must agree each time, so these never run by themselves. */
    public boolean needsConsent() { return consentPurpose() != null; }

    /** The consent this check runs on, or null if it needs none of its own. */
    public ConsentPurpose consentPurpose() {
        return this == BUREAU_PULL ? ConsentPurpose.CREDIT_REPORT
                : this == ACCOUNT_AGGREGATOR ? ConsentPurpose.BANK_STATEMENTS : null;
    }

    public static IntegrationKind bySource(String source) {
        for (IntegrationKind k : values()) if (k.source.equals(source)) return k;
        return null;
    }
}
