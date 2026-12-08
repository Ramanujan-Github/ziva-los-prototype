package com.ram.los.dto;

import java.util.Map;

/** submit=false saves a draft without validation; submit=true validates and opens the stage gate. */
public record SaveFormRequest(Map<String, Object> data, boolean submit) {}