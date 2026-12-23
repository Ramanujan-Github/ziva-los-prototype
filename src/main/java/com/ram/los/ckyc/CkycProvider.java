package com.ram.los.ckyc;

import com.ram.los.enums.CkycIdType;

/**
 * A CKYC vendor. It is separate from IntegrationProvider because it runs before the
 * application exists and takes three steps: search, customer OTP, download.
 * A real vendor is a new implementation, switched on per client in clients.yml.
 * Any method may throw CkycUnavailableException.
 */
public interface CkycProvider {

    /** e.g. "mock". */
    String provider();

    /** Search returns masked details only: nothing personal is shown before consent. */
    SearchResult search(CkycIdType idType, String idNumber);

    /** Sends an OTP to the customer's mobile. Not sent if it isn't the one registered with CKYC. */
    OtpResult sendOtp(String reference, String mobile);

    /** The full record, or null if the OTP is wrong. */
    CkycRecord download(String reference, String otp);

    /** 'reference' identifies the search to the vendor in the next two steps. */
    record SearchResult(boolean found, String reference, String maskedNumber, String maskedName) {
        public static SearchResult notFound() {
            return new SearchResult(false, null, null, null);
        }
    }

    record OtpResult(boolean sent, String message) {}
}
