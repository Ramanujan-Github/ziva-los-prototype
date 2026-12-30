package com.ram.los.dto;

/** 'consent': the customer agreed to this check just now. Not needed if an earlier consent is still valid. */
public record RunCheckRequest(boolean consent) {}
