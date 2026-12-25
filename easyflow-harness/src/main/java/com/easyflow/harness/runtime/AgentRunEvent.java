package com.easyflow.harness.runtime;

import com.easyflow.harness.AgentResult;
import com.easyflow.harness.StopReason;

import java.time.Instant;

/**
 * Sealed hierarchy of events emitted by a {@link HarnessRuntime} during
 * an {@link AgentRun}. Subscribe via
 * {@link AgentRun#addListener(AgentRunListener)} or
 * {@link HarnessRuntime#events(String, AgentRunListener)}.
 *
 * <p>Events are observational and must not block the run thread — a
 * failing listener is logged and skipped.</p>
 */
public sealed interface AgentRunEvent {

    String runId();
    Instant at();

    /** The runtime has accepted the submission and spawned a worker. */
    record Started(String runId, Instant at, String agentName) implements AgentRunEvent {}

    /** A reasoning turn has been dispatched to the model. */
    record TurnStarted(String runId, Instant at, int turnIndex, int messages)
            implements AgentRunEvent {}

    /** A tool invocation finished (success or error). */
    record ToolInvoked(String runId, Instant at,
                       String toolName, boolean success, long durationMs)
            implements AgentRunEvent {}

    /**
     * The run paused because a destructive tool call needs approval.
     * Call {@link HarnessRuntime#approve(String, String)} or
     * {@link HarnessRuntime#reject(String, String)} to resolve.
     */
    record NeedsApproval(String runId, Instant at, String toolName)
            implements AgentRunEvent {}

    /** The run finished — success, stop condition, or any non-error terminal reason. */
    record Completed(String runId, Instant at, AgentResult result) implements AgentRunEvent {
        public StopReason stopReason() { return result.stopReason(); }
    }

    /** The run failed with an unexpected exception. */
    record Failed(String runId, Instant at, Throwable error) implements AgentRunEvent {}

    /** The run was cancelled. */
    record Cancelled(String runId, Instant at) implements AgentRunEvent {}
}
