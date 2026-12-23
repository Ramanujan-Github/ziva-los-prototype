package com.ram.los.service;

import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.ram.los.entity.LeadIntake;
import com.ram.los.enums.IdentitySource;
import com.ram.los.repository.LeadIntakeRepository;

import lombok.RequiredArgsConstructor;

/**
 * What forms can use as kyc.<name>, wherever the details came from. The verified* values lock
 * their fields, so they are given only for details that came from a trusted source.
 */
@Service
@RequiredArgsConstructor
public class KycPrefill {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

    private final LeadIntakeRepository intakeRepo;
    private final CkycService ckyc;
    private final FormEngine engine;

    public Map<String, Object> forApplication(Long applicationId) {
        return intakeRepo.findByApplicationId(applicationId).map(this::fromIntake)
                .orElseGet(() -> ckyc.prefillFor(applicationId));
    }

    private Map<String, Object> fromIntake(LeadIntake in) {
        Map<String, Object> record = engine.read(in.getIdentityData());
        Map<String, Object> out = new HashMap<>(record);
        out.put("pan", in.getPan());
        out.put("mobile", in.getMobile());
        out.put("entryMode", in.getIdentitySource().name());
        out.put("fetchedAt", in.getIdentityAt().format(WHEN));
        if (in.getIdentitySource() != IdentitySource.MANUAL) {
            out.put("verifiedName", record.get("fullName"));
            out.put("verifiedDob", record.get("dateOfBirth"));
            // a PAN in another name stays editable, so it can be corrected
            if ("SUCCESS".equals(engine.read(in.getPanResult()).get("status"))) out.put("verifiedPan", in.getPan());
        }
        return out;
    }
}
