package com.easyflow.harness;

import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallDecision;

/**
 * Policy applied when the current {@link com.easyflow.autonomy.AutonomyPolicy}
 * requires approval for a destructive tool call.
 *
 * <p>The handler is consulted by the harness via a
 * {@link com.easyflow.agent.hook.AgentHook#beforeToolCall} hook. It
 * returns a {@link ToolCallDecision} that overrides the default
 * NEEDS_APPROVAL path only for strategies that can resolve the gate
 * programmatically ({@link #autoApprove()}). The {@link #denyAll()} and
 * {@link #pauseForHuman()} strategies let autonomy enforcement fire as
 * usual.</p>
 */
@FunctionalInterface
public interface ApprovalHandler {

    /** Decide what to do about an approval-gated tool call. */
    ToolCallDecision decide(ToolCallContext ctx);

    /**
     * Grant every destructive tool so approval gates never fire. Useful
     * for canary or test environments. <strong>Not</strong> recommended
     * for production workloads that run against mutating systems.
     */
    static ApprovalHandler autoApprove() {
        return ctx -> ToolCallDecision.proceed();
    }

    /** Deny every destructive call that would otherwise need approval. */
    static ApprovalHandler denyAll() {
        return ctx -> ToolCallDecision.deny(
                "approval handler denied destructive tool '"
                        + (ctx.toolCall() != null ? ctx.toolCall().name() : "?") + "'");
    }

    /**
     * Let the autonomy check fire as normal. The harness converts the
     * resulting {@link com.easyflow.autonomy.AutonomyViolationException}
     * into a {@link StopReason#NEEDS_APPROVAL} result so the caller can
     * capture a durable checkpoint and resume after human approval
     * (phase 4).
     */
    static ApprovalHandler pauseForHuman() {
        return ctx -> ToolCallDecision.requireApproval();
    }
}
