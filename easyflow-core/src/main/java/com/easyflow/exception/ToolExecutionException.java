package com.easyflow.exception;

/**
 * Thrown when a {@link com.easyflow.agent.Tool} fails during execution.
 */
public class ToolExecutionException extends EasyFlowException {

    private final String toolName;

    public ToolExecutionException(String toolName, String message, Throwable cause) {
        super("Tool '" + toolName + "' failed: " + message, cause);
        this.toolName = toolName;
    }

    public String getToolName() {
        return toolName;
    }
}
