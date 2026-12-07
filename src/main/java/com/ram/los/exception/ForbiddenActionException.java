package com.ram.los.exception;

/** Caller's role is not allowed to act on this stage. */
public class ForbiddenActionException extends RuntimeException {
    public ForbiddenActionException(String msg) { super(msg); }
}