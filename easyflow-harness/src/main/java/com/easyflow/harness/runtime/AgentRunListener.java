package com.easyflow.harness.runtime;

/**
 * Observer of {@link AgentRunEvent}s emitted by a {@link HarnessRuntime}.
 *
 * <p>Listeners run on the runtime's worker thread immediately after the
 * event is produced; keep them cheap. The runtime catches and logs any
 * exception so a misbehaving listener does not sink the run.</p>
 */
@FunctionalInterface
public interface AgentRunListener {

    void onEvent(AgentRunEvent event);
}
