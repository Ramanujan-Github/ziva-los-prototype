package com.ram.los.identity;

import com.ram.los.identity.DigiLockerProvider.AadhaarDetails;

/** Reads the signed QR code on an Aadhaar card. Needs no OTP and no account. */
public interface AadhaarQrReader {
    String provider();

    QrResult read(String qrText);

    /** ALTERED: the code was read, but UIDAI's signature does not match its contents. */
    enum QrStatus { VALID, UNREADABLE, ALTERED }

    record QrResult(QrStatus status, AadhaarDetails details) {}
}
