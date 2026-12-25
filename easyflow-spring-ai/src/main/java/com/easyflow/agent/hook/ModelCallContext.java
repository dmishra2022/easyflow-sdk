package com.easyflow.agent.hook;

import com.easyflow.agent.AgentContext;
import com.easyflow.core.FlowContext;
import org.springframework.ai.chat.messages.Message;

import java.util.List;

/**
 * Snapshot passed to {@link AgentHook#beforeModelCall(ModelCallContext)}
 * and {@link AgentHook#afterModelCall(ModelCallContext,
 * org.springframework.ai.chat.model.ChatResponse)}.
 *
 * <p>Hooks may read this record but must not mutate the collections it
 * exposes — the PROMPT guardrails and
 * {@link com.easyflow.agent.context.ContextPolicy context policy} have
 * already run by the time hooks observe the messages.</p>
 *
 * @param agentContext the per-run agent context
 * @param shared       the flow-wide shared context
 * @param messagesToSend the exact message list that will be sent to the
 *                     model (after prompt guardrails and context policy)
 * @param turnIndex    1-based index of the turn about to be invoked
 * @param agentNodeName routing name of the enclosing agent node
 */
public record ModelCallContext(
        AgentContext agentContext,
        FlowContext<?> shared,
        List<Message> messagesToSend,
        int turnIndex,
        String agentNodeName) {
}
