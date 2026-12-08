package com.ram.los.enums;

/** Outside services the LOS calls. 'source' is the name forms use to pre-fill from the latest result. */
public enum IntegrationKind {
    PAN_VERIFY("PAN verification", "pan"),
    BUREAU_PULL("Credit bureau (CIBIL) pull", "bureau"),
    PENNY_DROP("Bank account check (penny drop)", "pennyDrop"),
    ACCOUNT_AGGREGATOR("Bank statements (Account Aggregator)", "aa");

    private final String title;
    private final String source;

    IntegrationKind(String title, String source) {
        this.title = title;
        this.source = source;
    }

    public String title() { return title; }
    public String source() { return source; }

    public static IntegrationKind bySource(String source) {
        for (IntegrationKind k : values()) if (k.source.equals(source)) return k;
        return null;
    }
}
