package com.easyflow.exception;

/**
 * Thrown when a {@link com.easyflow.core.Flow} fails during orchestration.
 */
public class FlowExecutionException extends EasyFlowException {

    private final String flowName;

    public FlowExecutionException(String flowName, String message, Throwable cause) {
        super("Flow '" + flowName + "' failed: " + message, cause);
        this.flowName = flowName;
    }

    public String getFlowName() {
        return flowName;
    }
}
