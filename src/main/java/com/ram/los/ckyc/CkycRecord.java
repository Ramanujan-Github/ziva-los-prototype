package com.ram.los.ckyc;

import java.util.LinkedHashMap;
import java.util.Map;

/** The KYC details a download returns. Any of them can be null: records are not always complete. */
public record CkycRecord(
        String fullName, String dateOfBirth, String gender, String fatherName, String motherName,
        String pan, String email, String currentAddress, String permanentAddress,
        String kycDate) {              // when the KYC was last updated in the registry

    public Map<String, Object> asMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fullName", fullName);
        m.put("dateOfBirth", dateOfBirth);
        m.put("gender", gender);
        m.put("fatherName", fatherName);
        m.put("motherName", motherName);
        m.put("pan", pan);
        m.put("email", email);
        m.put("currentAddress", currentAddress);
        m.put("permanentAddress", permanentAddress);
        m.put("kycDate", kycDate);
        return m;
    }
}
