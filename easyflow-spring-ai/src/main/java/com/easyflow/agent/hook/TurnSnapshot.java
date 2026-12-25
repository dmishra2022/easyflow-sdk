package com.easyflow.agent.hook;

import com.easyflow.agent.AgentContext;
import com.easyflow.core.FlowContext;
import org.springframework.ai.chat.model.ChatResponse;

/**
 * Passed to {@link AgentHook#onTurnEnd(TurnSnapshot)} after the full
 * {@code beforeModelCall / invokeModel / afterModelCall} cycle finishes,
 * giving hooks a single callback to append a trajectory record (used by
 * the agent harness to build its {@code Trajectory}).
 *
 * @param agentContext the per-run agent context
 * @param shared       the flow-wide shared context
 * @param response     the ChatResponse returned by the model (may be
 *                     {@code null} if the turn short-circuited, e.g.
 *                     hit the turn limit before invoking the model)
 * @param turnIndex    1-based turn index of the completed turn
 * @param promptTokens tokens consumed on the prompt
 * @param completionTokens tokens consumed on the completion
 * @param costCents    cost attributed to this turn via the configured
 *                     cost estimator (0 when no estimator / free)
 */
public record TurnSnapshot(
        AgentContext agentContext,
        FlowContext<?> shared,
        ChatResponse response,
        int turnIndex,
        long promptTokens,
        long completionTokens,
        long costCents) {
}
