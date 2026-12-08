package com.ram.los.dto;

import com.ram.los.config.LosProperties.FormDef;
import com.ram.los.enums.Role;
import java.time.LocalDateTime;
import java.util.Map;

/** A form as the UI needs it: definition + current values + whether this user can edit it now. */
public record FormView(
        String key, String title, String stage, Role owner,
        String status,                 // NOT_STARTED, DRAFT or SUBMITTED
        boolean editable,
        FormDef definition,
        Map<String, Object> data,
        String submittedBy, LocalDateTime submittedAt) {}