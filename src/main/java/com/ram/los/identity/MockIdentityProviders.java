package com.ram.los.identity;

import org.springframework.stereotype.Component;

/**
 * Demo inputs. DigiLocker: a mobile ending in 1111 has no account; the OTP is 123456.
 * QR: DEMO-AADHAAR-QR is valid, adding -DAMAGED or -ALTERED gives the other results.
 */
final class MockIdentityProviders {

    private MockIdentityProviders() {}

    @Component
    static class MockDigiLocker implements DigiLockerProvider {
        @Override
        public String provider() { return "mock"; }

        @Override
        public StartResult start(String mobile) {
            if (mobile.endsWith("1111"))
                return new StartResult(false, null, "No DigiLocker account for this mobile");
            return new StartResult(true, mobile, "OTP sent to XXXXXX" + mobile.substring(6) + " (demo OTP: 123456)");
        }

        @Override
        public AadhaarDetails fetch(String reference, String otp) {
            return "123456".equals(otp) ? details(reference) : null;
        }
    }

    @Component
    static class MockAadhaarQr implements AadhaarQrReader {
        private static final String VALID = "DEMO-AADHAAR-QR";

        @Override
        public String provider() { return "mock"; }

        @Override
        public QrResult read(String qrText) {
            if (qrText.equals(VALID)) return new QrResult(QrStatus.VALID, details(qrText));
            return new QrResult(qrText.equals(VALID + "-ALTERED") ? QrStatus.ALTERED : QrStatus.UNREADABLE, null);
        }
    }

    private static DigiLockerProvider.AadhaarDetails details(String key) {
        return new DigiLockerProvider.AadhaarDetails(DemoPeople.aadhaar(key),
                String.format("%04d", DemoPeople.seed(key) % 10_000));
    }
}
