package com.easyflow.exception;

/**
 * Thrown when a node or flow execution exceeds its configured timeout.
 */
public class FlowTimeoutException extends EasyFlowException {

    private final Long timeoutMs;

    public FlowTimeoutException(Long timeoutMs) {
        super("Execution timed out after " + timeoutMs + "ms");
        this.timeoutMs = timeoutMs;
    }

    public Long getTimeoutMs() {
        return timeoutMs;
    }
}
