package com.ram.los.exception;

import java.util.Map;

public class FormValidationException extends RuntimeException {
    private final Map<String, String> errors;

    public FormValidationException(Map<String, String> errors) {
        super("Form has " + errors.size() + " problem(s)");
        this.errors = errors;
    }

    public Map<String, String> getErrors() { return errors; }
}