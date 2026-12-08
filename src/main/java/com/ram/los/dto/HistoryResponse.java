package com.ram.los.dto;

import java.time.LocalDateTime;

import com.ram.los.entity.StageHistory;
import com.ram.los.enums.HistoryAction;

public record HistoryResponse(Long id, String fromStage, String toStage, HistoryAction action,
                              String reason, String category, String actedBy, LocalDateTime actedAt) {
    public static HistoryResponse from(StageHistory h) {
        return new HistoryResponse(h.getId(), h.getFromStage(), h.getToStage(), h.getAction(),
                h.getReason(), h.getCategory(), h.getActedBy(), h.getActedAt());
    }
}
