package com.ram.los.dto;

/** A value that is different now from when a reviewed form was submitted. */
public record FieldChange(String field, String label, Object atSubmission, Object now) {}
