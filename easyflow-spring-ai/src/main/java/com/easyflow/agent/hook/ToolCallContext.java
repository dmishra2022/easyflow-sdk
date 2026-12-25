package com.easyflow.agent.hook;

import com.easyflow.agent.AgentContext;
import com.easyflow.agent.Tool;
import com.easyflow.core.FlowContext;
import org.springframework.ai.chat.messages.AssistantMessage;

import java.util.Map;

/**
 * Snapshot passed to {@link AgentHook#beforeToolCall(ToolCallContext)}
 * and {@link AgentHook#afterToolCall(ToolCallContext, ToolCallOutcome)}.
 *
 * <p>Hooks may inspect the arguments and tool and return a
 * {@link ToolCallDecision} to steer execution. The {@code tool} field is
 * {@code null} when the model asked for a tool that isn't registered on
 * the agent context — hooks can still opt to short-circuit with a
 * fallback result in that case.</p>
 *
 * @param agentContext the per-run agent context
 * @param shared       the flow-wide shared context
 * @param toolCall     the raw tool-call from the assistant message
 * @param tool         the resolved {@link Tool} (null if missing)
 * @param arguments    the parsed argument map (may be empty / contain
 *                     {@code _raw} for malformed JSON)
 * @param callIndex    0-based index of this call within the current
 *                     dispatch batch
 */
public record ToolCallContext(
        AgentContext agentContext,
        FlowContext<?> shared,
        AssistantMessage.ToolCall toolCall,
        Tool tool,
        Map<String, Object> arguments,
        int callIndex) {
}
