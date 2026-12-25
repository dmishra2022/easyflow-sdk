package com.easyflow.exception;

/**
 * Thrown when a {@link com.easyflow.core.Node} fails during execution.
 */
public class NodeExecutionException extends EasyFlowException {

    private final String nodeName;

    public NodeExecutionException(String nodeName, String message, Throwable cause) {
        super("Node '" + nodeName + "' failed: " + message, cause);
        this.nodeName = nodeName;
    }

    public String getNodeName() {
        return nodeName;
    }
}
