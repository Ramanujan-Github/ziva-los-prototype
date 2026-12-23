package com.ram.los.ckyc;

/** The CKYC service timed out or returned an error. The lead continues by manual entry. */
public class CkycUnavailableException extends RuntimeException {
    public CkycUnavailableException(String message) {
        super(message);
    }
}
