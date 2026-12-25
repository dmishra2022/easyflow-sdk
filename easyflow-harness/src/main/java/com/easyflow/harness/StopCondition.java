package com.easyflow.harness;

import com.easyflow.agent.AgentContext;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;

/**
 * Early-stop predicate evaluated by the harness after every model call
 * and every tool-dispatch batch. When a stop condition matches the run
 * ends with {@link StopReason#STOP_CONDITION}, without being treated as
 * an error.
 *
 * <p>Implementations see the agent's current {@link AgentContext}, which
 * contains the latest {@link ChatResponse} ({@link AgentContext#getLastResponse()}),
 * the full message history, and a view of the tools registered on the
 * run. The second argument is a list of tool names dispatched in the
 * most recent {@code ToolExecutorNode} call, useful for
 * {@link #toolCalled(String)}.</p>
 */
@FunctionalInterface
public interface StopCondition {

    /** Never stops. The default. */
    StopCondition NEVER = (ctx, recentTools) -> false;

    boolean matches(AgentContext ctx, List<String> recentTools);

    /** Match when the given tool was invoked in the most recent batch. */
    static StopCondition toolCalled(String toolName) {
        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException("toolName must not be blank");
        }
        return (ctx, recent) -> recent != null && recent.contains(toolName);
    }

    /**
     * Match when the assistant text of the most recent model response
     * matches {@code pattern} (full-string regex). Tool-only replies
     * (empty text + tool calls) never match.
     */
    static StopCondition textMatches(String pattern) {
        Pattern p = Pattern.compile(pattern);
        return (ctx, recent) -> {
            ChatResponse last = ctx.getLastResponse();
            if (last == null || last.getResult() == null) return false;
            AssistantMessage out = last.getResult().getOutput();
            if (out == null) return false;
            String text = out.getText();
            if (text == null || text.isEmpty()) return false;
            return p.matcher(text).find();
        };
    }

    /** Match when a tool response carrying a given id is present in history. */
    static StopCondition toolResponded(String toolName) {
        return (ctx, recent) -> ctx.getMessages().stream()
                .anyMatch(m -> m instanceof ToolResponseMessage trm
                        && trm.getResponses().stream().anyMatch(r -> toolName.equals(r.name())));
    }

    /** Lift an arbitrary predicate. */
    static StopCondition custom(BiPredicate<AgentContext, List<String>> predicate) {
        return predicate::test;
    }

    /** Combine two conditions with OR. */
    default StopCondition or(StopCondition other) {
        if (other == null) return this;
        return (ctx, recent) -> matches(ctx, recent) || other.matches(ctx, recent);
    }
}
