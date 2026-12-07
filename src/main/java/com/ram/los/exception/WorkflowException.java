package com.ram.los.exception;

/** A workflow or business rule was violated (wrong state, pending tracks, etc.). */
public class WorkflowException extends RuntimeException {
    public WorkflowException(String msg) { super(msg); }
}