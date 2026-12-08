package com.ram.los.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** R7: where files are sent back from, and why. */
public record SendBackReport(
        int total,
        int inferred,                                  // categorised from the remark, not chosen by the user
        Map<String, Integer> byCategory,               // category -> count
        Map<String, Integer> byStage,                  // stage sent back from -> count
        Map<String, Map<String, Integer>> matrix,      // stage -> category -> count
        Map<String, String> labels,                    // category code -> label
        List<Item> recent) {

    public record Item(Long applicationId, String fromStage, String toStage, String category, boolean inferred,
                       String reason, String actedBy, LocalDateTime actedAt) {}
}
