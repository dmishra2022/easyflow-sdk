package com.easyflow.harness.runtime;

import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.ModelCallContext;
import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallOutcome;

import java.time.Instant;
import java.util.Objects;

/**
 * Agent hook that translates harness-internal callbacks into
 * {@link AgentRunEvent}s on the supplied {@link AgentRun}. Installed per
 * run by {@link HarnessRuntime}; never shared across runs.
 */
public final class RuntimeEventHook implements AgentHook {

    private final AgentRun run;

    public RuntimeEventHook(AgentRun run) {
        this.run = Objects.requireNonNull(run, "run");
    }

    @Override
    public void beforeModelCall(ModelCallContext ctx) {
        run.fire(new AgentRunEvent.TurnStarted(
                run.runId(), Instant.now(),
                ctx.turnIndex(), ctx.messagesToSend().size()));
    }

    @Override
    public void afterToolCall(ToolCallContext ctx, ToolCallOutcome outcome) {
        run.fire(new AgentRunEvent.ToolInvoked(
                run.runId(), Instant.now(),
                ctx.toolCall() != null ? ctx.toolCall().name() : "?",
                outcome.success(), outcome.durationMs()));
    }
}
