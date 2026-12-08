package com.ram.los.integration;

import com.ram.los.exception.BadRequestException;

/** A call can't be made because an input is missing (e.g. no PAN yet). */
public class IntegrationInputException extends BadRequestException {
    public IntegrationInputException(String message) {
        super(message);
    }
}
