package com.ram.los.enums;

/** Where a customer's identity details can come from. Clients list the ones they use, in the order to try them. */
public enum IdentitySource {
    CKYC("CKYC"), DIGILOCKER("DigiLocker"), AADHAAR_QR("Aadhaar QR"), MANUAL("Manual entry");

    private final String title;

    IdentitySource(String title) { this.title = title; }

    public String title() { return title; }
}
