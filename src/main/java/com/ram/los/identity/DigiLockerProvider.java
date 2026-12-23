package com.ram.los.identity;

import com.ram.los.ckyc.CkycRecord;

/**
 * Aadhaar details from DigiLocker, with the customer's approval. In a real integration the
 * customer signs in on DigiLocker's own page; the mock stands in for that with an OTP.
 */
public interface DigiLockerProvider {
    String provider();

    StartResult start(String mobile);

    /** The Aadhaar details, or null if the customer's sign-in failed. */
    AadhaarDetails fetch(String reference, String otp);

    record StartResult(boolean available, String reference, String message) {}

    /** Only the last 4 digits of the Aadhaar number are ever kept. */
    record AadhaarDetails(CkycRecord record, String aadhaarLast4) {}
}
