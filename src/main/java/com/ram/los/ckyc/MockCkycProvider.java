package com.ram.los.ckyc;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.ram.los.enums.CkycIdType;

/**
 * Made-up CKYC records, repeatable: the same PAN always gives the same person.
 * Demo inputs: PAN ending in N (or CKYC number ending in 0000) is not found, PAN ending in X
 * means the service is down, a mobile ending in 0000 isn't registered. The OTP is always 123456.
 */
@Component
class MockCkycProvider implements CkycProvider {

    private static final String OTP = "123456";

    private static final String[][] PEOPLE = {
        // name, gender, father, mother
        {"RAVI KUMAR SUBRAMANIAN", "MALE", "SUBRAMANIAN NATARAJAN", "LAKSHMI SUBRAMANIAN"},
        {"PRIYA LAKSHMI RAGHAVAN", "FEMALE", "RAGHAVAN IYER", "KAMALA RAGHAVAN"},
        {"MOHAMMED IMRAN SHERIFF", "MALE", "ABDUL SHERIFF", "FATHIMA SHERIFF"},
        {"ANITHA MARY JOSEPH", "FEMALE", "JOSEPH THOMAS", "ROSE JOSEPH"},
    };
    private static final String[] ADDRESSES = {
        "12, Gandhi Street, Velachery, Chennai 600042",
        "4/7, Lake View Road, Tambaram, Chennai 600045",
        "28, Market Road, Gandhipuram, Coimbatore 641012",
        "9, Temple Street, Srirangam, Tiruchirappalli 620006",
        "51, North Car Street, Madurai 625001",
    };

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
                : String.format("%04d", seed(idNumber) % 10_000);
        String name = PEOPLE[seed(idNumber) % PEOPLE.length][0];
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
        int s = seed(id);
        String[] p = PEOPLE[s % PEOPLE.length];
        String pan = reference.startsWith("PAN:") ? id : String.format("CKYCP%04dK", s % 10_000);
        String email = p[0].toLowerCase().replace(' ', '.') + "@example.com";
        return new CkycRecord(p[0], LocalDate.of(1970 + s % 28, 1 + s % 12, 1 + s % 28).toString(),
                p[1], p[2], p[3], pan, email,
                ADDRESSES[s % ADDRESSES.length], ADDRESSES[(s + 2) % ADDRESSES.length],
                LocalDate.of(2018 + s % 8, 1 + s % 12, 1 + s % 28).toString());
    }

    private void simulateLatency() {
        if (latencyMs <= 0) return;
        try {
            Thread.sleep(latencyMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static int seed(String text) {
        return Math.abs(text.hashCode() % 1_000_000);
    }

    /** "RAVI KUMAR" -> "R*** K****" */
    private static String mask(String name) {
        return Arrays.stream(name.split(" "))
                .map(w -> w.charAt(0) + "*".repeat(w.length() - 1)).collect(Collectors.joining(" "));
    }
}
