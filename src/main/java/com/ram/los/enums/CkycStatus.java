package com.ram.los.enums;

/**
 * Where a CKYC fetch stands. Only FETCHED fills the lead; every other status
 * leaves the user free to enter the details by hand.
 */
public enum CkycStatus {
    FOUND, NOT_FOUND, OTP_SENT, FETCHED,
    /** Too many wrong OTPs. */
    FAILED,
    /** The CKYC service did not answer. */
    UNAVAILABLE
}
