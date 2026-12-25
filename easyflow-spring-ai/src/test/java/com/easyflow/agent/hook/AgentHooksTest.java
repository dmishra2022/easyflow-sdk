package com.easyflow.agent.hook;

import com.easyflow.agent.AgentContext;
import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AgentHooks} fans observational callbacks out to every hook in
 * order and returns the first non-{@code PROCEED} decision from
 * {@link AgentHook#beforeToolCall}.
 */
class AgentHooksTest {

    static class RecordingHook implements AgentHook {
        final List<String> calls = new ArrayList<>();
        @Override public void beforeModelCall(ModelCallContext ctx) { calls.add("before:" + ctx.turnIndex()); }
        @Override public void afterModelCall(ModelCallContext ctx, ChatResponse r) { calls.add("after:" + ctx.turnIndex()); }
        @Override public void afterToolCall(ToolCallContext ctx, ToolCallOutcome o) { calls.add("tool:" + ctx.toolCall().name() + ":" + o.success()); }
        @Override public void onTurnEnd(TurnSnapshot s) { calls.add("end:" + s.turnIndex()); }
    }

    @Test
    void observationalCallbacksFanOutInOrder() {
        RecordingHook a = new RecordingHook();
        RecordingHook b = new RecordingHook();
        AgentHooks hooks = AgentHooks.of(a, b);

        AgentContext agentCtx = new AgentContext();
        FlowContext<Object> shared = new FlowContext<>(null);
        ModelCallContext mctx = new ModelCallContext(agentCtx, shared,
                List.of(), 1, "agent");

        hooks.beforeModelCall(mctx);
        hooks.afterModelCall(mctx, null);
        hooks.onTurnEnd(new TurnSnapshot(agentCtx, shared, null, 1, 0, 0, 0));

        assertEquals(List.of("before:1", "after:1", "end:1"), a.calls);
        assertEquals(List.of("before:1", "after:1", "end:1"), b.calls);
    }

    @Test
    void beforeToolCallReturnsFirstNonProceedDecision() {
        AgentHook proceed = new AgentHook() {};
        AgentHook deny = new AgentHook() {
            @Override public ToolCallDecision beforeToolCall(ToolCallContext ctx) {
                return ToolCallDecision.deny("budget cut");
            }
        };
        AgentHook shouldNotRun = new AgentHook() {
            @Override public ToolCallDecision beforeToolCall(ToolCallContext ctx) {
                throw new AssertionError("later hooks should not be consulted");
            }
        };
        AgentHooks hooks = AgentHooks.of(proceed, deny, shouldNotRun);

        ToolCallDecision d = hooks.beforeToolCall(new ToolCallContext(
                new AgentContext(), new FlowContext<>(null),
                new org.springframework.ai.chat.messages.AssistantMessage.ToolCall(
                        "id", "function", "noop", "{}"),
                null, Map.of(), 0));

        assertEquals(ToolCallDecision.Action.DENY, d.action());
        assertEquals("budget cut", d.reason());
    }

    @Test
    void failingHookIsLoggedButDoesNotStopOthers() {
        RecordingHook healthy = new RecordingHook();
        AgentHook broken = new AgentHook() {
            @Override public void beforeModelCall(ModelCallContext ctx) {
                throw new RuntimeException("boom");
            }
        };
        AgentHooks hooks = AgentHooks.of(broken, healthy);

        hooks.beforeModelCall(new ModelCallContext(new AgentContext(),
                new FlowContext<>(null), List.of(), 1, "agent"));

        assertTrue(healthy.calls.contains("before:1"),
                "healthy hook must still run even when earlier hook throws");
    }

    @Test
    void emptyCompositeReturnsProceed() {
        ToolCallDecision d = AgentHooks.EMPTY.beforeToolCall(new ToolCallContext(
                new AgentContext(), new FlowContext<>(null),
                new org.springframework.ai.chat.messages.AssistantMessage.ToolCall(
                        "id", "function", "noop", "{}"),
                null, Map.of(), 0));
        assertSame(ToolCallDecision.Action.PROCEED, d.action());
    }

    @Test
    void toolCallDecisionFactoriesCarryExpectedPayload() {
        assertEquals(ToolCallDecision.Action.PROCEED, ToolCallDecision.proceed().action());
        assertEquals("nope", ToolCallDecision.deny("nope").reason());
        assertEquals(Map.of("x", 1), ToolCallDecision.replaceArguments(Map.of("x", 1)).newArguments());
        assertEquals("fallback", ToolCallDecision.shortCircuit("fallback").shortCircuitResult());
        assertEquals(ToolCallDecision.Action.REQUIRE_APPROVAL, ToolCallDecision.requireApproval().action());
    }
}
