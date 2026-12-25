package com.easyflow.agent.hook;

import org.springframework.ai.chat.model.ChatResponse;

/**
 * Observer / interceptor SPI for the agent pipeline.
 *
 * <p>Hooks run inside the host flow — between PROMPT guardrails and the
 * model call, between model response and RESPONSE guardrails, around
 * every tool invocation, and at the end of each turn. They are the
 * extension point the agent harness uses to build its {@code Trajectory}
 * without piggy-backing on the global audit sink.</p>
 *
 * <p>Install hooks via {@code AgentNode.setHooks(AgentHooks)} and
 * {@code ToolExecutorNode.setHooks(AgentHooks)}. Both nodes need the
 * same composite today because the SPI is still split across them; a
 * future revision of the harness may collapse that.</p>
 *
 * <p>All methods default to no-op so implementors only wire in the ones
 * they care about. {@link #beforeToolCall(ToolCallContext)} defaults to
 * {@link ToolCallDecision#proceed() proceed}.</p>
 *
 * <p>Thread-safety: a single hook instance can be invoked from multiple
 * threads when a parent flow runs two agents in parallel. Implementations
 * must either be stateless or guard their mutable state.</p>
 */
public interface AgentHook {

    /** No-op hook useful as a composition base. */
    AgentHook NOOP = new AgentHook() {};

    default void beforeModelCall(ModelCallContext ctx) {}

    default void afterModelCall(ModelCallContext ctx, ChatResponse response) {}

    default ToolCallDecision beforeToolCall(ToolCallContext ctx) {
        return ToolCallDecision.proceed();
    }

    default void afterToolCall(ToolCallContext ctx, ToolCallOutcome outcome) {}

    default void onTurnEnd(TurnSnapshot snapshot) {}
}
