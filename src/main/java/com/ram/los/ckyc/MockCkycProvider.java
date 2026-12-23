package com.ram.los.ckyc;

import java.util.Arrays;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ram.los.enums.CkycIdType;
import com.ram.los.identity.DemoPeople;

/**
 * Made-up CKYC records, repeatable: the same PAN always gives the same person.
 * Demo inputs: PAN ending in N (or CKYC number ending in 0000) is not found, PAN ending in X
 * means the service is down, a mobile ending in 0000 isn't registered. The OTP is always 123456.
 */
@Component
class MockCkycProvider implements CkycProvider {

    private static final String OTP = "123456";

    @Value("${los.mock.latency-ms:0}")
    private int latencyMs;

    @Override
    public String provider() {
        return "mock";
    }

    @Override
    public SearchResult search(CkycIdType idType, String idNumber) {
        simulateLatency();
        if (idType == CkycIdType.PAN && idNumber.endsWith("X"))
            throw new CkycUnavailableException("mock: service down");
        if (idNumber.endsWith(idType == CkycIdType.PAN ? "N" : "0000")) return SearchResult.notFound();

        String last4 = idType == CkycIdType.CKYC_NUMBER ? idNumber.substring(10)
                : String.format("%04d", DemoPeople.seed(idNumber) % 10_000);
        String name = DemoPeople.name(idNumber);
        return new SearchResult(true, idType + ":" + idNumber, "XXXXXXXXXX" + last4, mask(name));
    }

    @Override
    public OtpResult sendOtp(String reference, String mobile) {
        simulateLatency();
        if (mobile.endsWith("0000"))
            return new OtpResult(false, "This mobile number is not the one registered with CKYC");
        return new OtpResult(true, "OTP sent to XXXXXX" + mobile.substring(6) + " (demo OTP: " + OTP + ")");
    }

    @Override
    public CkycRecord download(String reference, String otp) {
        simulateLatency();
        if (!OTP.equals(otp)) return null;

        String id = reference.substring(reference.indexOf(':') + 1);
        String pan = reference.startsWith("PAN:") ? id : String.format("CKYCP%04dK", DemoPeople.seed(id) % 10_000);
        return DemoPeople.full(id, pan);
    }

    private void simulateLatency() {
        if (latencyMs <= 0) return;
        try {
            Thread.sleep(latencyMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** "RAVI KUMAR" -> "R*** K****" */
    private static String mask(String name) {
        return Arrays.stream(name.split(" "))
                .map(w -> w.charAt(0) + "*".repeat(w.length() - 1)).collect(Collectors.joining(" "));
    }
}
