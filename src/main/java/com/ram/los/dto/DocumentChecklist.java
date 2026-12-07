package com.ram.los.dto;

import java.util.List;

public record DocumentChecklist(
        String uploadStage, String verifyStage,
        int required, int uploaded, int verified,
        List<DocumentItem> items) {}