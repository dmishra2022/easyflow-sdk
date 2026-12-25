package com.easyflow.exception;

/**
 * Base exception for all EasyFlow errors.
 */
public class EasyFlowException extends RuntimeException {

    public EasyFlowException(String message) {
        super(message);
    }

    public EasyFlowException(String message, Throwable cause) {
        super(message, cause);
    }
}
