package com.ram.los.dto;

import java.time.LocalDateTime;

import com.ram.los.entity.AccessLog;
import com.ram.los.enums.ViewedItem;

public record AccessLogView(Long id, ViewedItem item, String detail, String viewedBy, LocalDateTime viewedAt) {
    public static AccessLogView from(AccessLog a) {
        return new AccessLogView(a.getId(), a.getItem(), a.getDetail(), a.getViewedBy(), a.getViewedAt());
    }
}
