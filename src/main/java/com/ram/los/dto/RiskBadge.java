package com.ram.los.dto;

/** Just the category, for the application page. Null if the client doesn't rate risk. */
public record RiskBadge(RiskView.Category category) {}
