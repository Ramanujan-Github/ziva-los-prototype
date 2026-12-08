package com.ram.los.integration;

import java.util.Map;

import com.ram.los.entity.Application;

/** What a provider may read: the application and the values saved in its forms (by form key). */
public record IntegrationContext(Application app, Map<String, Map<String, Object>> forms) {

    /** A value from a form, or a clear error telling the user what to fill first. */
    public String require(String form, String field, String what) {
        Map<String, Object> f = forms.get(form);
        Object v = f == null ? null : f.get(field);
        if (v == null || v.toString().isBlank())
            throw new IntegrationInputException("Enter the " + what + " (and save the form) first");
        return v.toString();
    }
}
