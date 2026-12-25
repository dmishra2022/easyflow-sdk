package com.easyflow.exception;

/**
 * Thrown when a {@link com.easyflow.core.Flow} orchestrates more node
 * transitions than its configured
 * {@link com.easyflow.core.Flow#setMaxSteps(int) step limit}.
 *
 * <p>The step limit is a defence against runaway reason / act agent loops
 * where a model keeps emitting tool calls indefinitely. Catching this
 * exception tells the caller the flow was truncated for safety; the
 * partial state is still on the shared {@link com.easyflow.core.FlowContext}
 * and compensations (if any) can be rolled back from it.</p>
 */
public class FlowStepLimitExceededException extends EasyFlowException {

    private static final long serialVersionUID = 1L;

    private final int maxSteps;
    private final String lastNodeName;

    public FlowStepLimitExceededException(int maxSteps, String lastNodeName) {
        super("Flow exceeded step limit of " + maxSteps
                + " (last node: " + lastNodeName + ")");
        this.maxSteps = maxSteps;
        this.lastNodeName = lastNodeName;
    }

    public int getMaxSteps() {
        return maxSteps;
    }

    public String getLastNodeName() {
        return lastNodeName;
    }
}
