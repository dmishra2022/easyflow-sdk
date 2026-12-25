package com.easyflow.harness.internal;

import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentContextAccess;
import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.ModelCallContext;
import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallOutcome;
import com.easyflow.core.FlowContext;
import com.easyflow.harness.StopCondition;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.List;

/**
 * Internal hook that evaluates the user-supplied {@link StopCondition}
 * after every model response and every tool invocation. When the
 * condition matches, the hook raises the signal via
 * {@link HarnessSignals#requestStop(FlowContext)} so the surrounding
 * harness loop can short-circuit at the next graph step.
 *
 * <p>The hook never cancels mid-turn: an in-flight model call completes,
 * and the following batch of tool dispatches is skipped by the
 * {@link StopGateNode}.</p>
 */
public final class StopConditionHook implements AgentHook {

    private final StopCondition condition;
    private final List<String> recentToolNames;

    public StopConditionHook(StopCondition condition, List<String> recentToolNames) {
        this.condition = condition != null ? condition : StopCondition.NEVER;
        this.recentToolNames = recentToolNames;
    }

    @Override
    public void afterModelCall(ModelCallContext ctx, ChatResponse response) {
        evaluate(ctx.shared(), ctx.agentContext());
    }

    @Override
    public void afterToolCall(ToolCallContext ctx, ToolCallOutcome outcome) {
        evaluate(ctx.shared(), ctx.agentContext());
    }

    private void evaluate(FlowContext<?> shared, AgentContext ctx) {
        if (condition == StopCondition.NEVER) return;
        if (shared == null) return;
        AgentContext agentContext = ctx != null ? ctx : AgentContextAccess.get(shared);
        if (agentContext == null) return;
        if (condition.matches(agentContext, recentToolNames)) {
            HarnessSignals.requestStop(shared);
        }
    }
}
