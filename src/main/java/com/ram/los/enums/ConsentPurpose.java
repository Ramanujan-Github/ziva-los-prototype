package com.ram.los.enums;

/** What a customer agrees to. 'wording' is what they are asked; a copy is kept with each consent. */
public enum ConsentPurpose {
    IDENTITY("Identity details", "The customer agrees to their PAN being checked and their identity details being fetched"),
    CREDIT_REPORT("Credit report", "The customer agrees to their credit report being fetched from a credit bureau"),
    BANK_STATEMENTS("Bank statements", "The customer agrees to six months of bank statements being fetched");

    private final String title;
    private final String wording;

    ConsentPurpose(String title, String wording) {
        this.title = title;
        this.wording = wording;
    }

    public String title() { return title; }
    public String wording() { return wording; }
}
