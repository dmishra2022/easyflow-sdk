package com.easyflow.harness.runtime;

/**
 * Lifecycle status of an {@link AgentRun} tracked by a
 * {@link HarnessRuntime}.
 *
 * <p>Transitions are strictly monotonic — once an {@link AgentRun}
 * reaches a terminal status ({@link #COMPLETED}, {@link #FAILED},
 * {@link #CANCELLED}) it never moves again.</p>
 */
public enum AgentRunStatus {

    /** The run has been submitted but not yet started by the executor. */
    PENDING,

    /** The agent loop is actively executing. */
    RUNNING,

    /**
     * The run paused because a destructive tool call requires approval.
     * Call {@link HarnessRuntime#approve(String, String)} or
     * {@link HarnessRuntime#reject(String, String)} to continue.
     */
    AWAITING_APPROVAL,

    /** Terminal: the run finished with any {@link com.easyflow.harness.StopReason#isSuccess()}
     *  category or any explicit non-error stop reason. */
    COMPLETED,

    /** Terminal: an uncaught exception terminated the run. */
    FAILED,

    /** Terminal: a caller cancelled the run. */
    CANCELLED;

    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }
}
