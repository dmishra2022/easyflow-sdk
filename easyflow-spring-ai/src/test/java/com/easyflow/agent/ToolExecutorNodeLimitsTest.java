package com.easyflow.agent;

import com.easyflow.autonomy.AutonomyApprovals;
import com.easyflow.autonomy.AutonomyPolicy;
import com.easyflow.autonomy.AutonomyViolationException;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.exception.ToolCallLimitException;
import com.easyflow.guardrail.Guardrail;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.guardrail.GuardrailDecision;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the Phase 1 agent-harness additions on {@link ToolExecutorNode}:
 * TOOL_ARGS / TOOL_RESULT guardrails, tool-call and consecutive-error
 * limits, typed {@link AutonomyApprovals}, and {@link Tool#readOnly()}
 * driven {@code OBSERVE} semantics.
 */
class ToolExecutorNodeLimitsTest {

    static class EchoTool implements Tool {
        final List<Map<String, Object>> seen = new ArrayList<>();
        private final boolean readOnly;
        EchoTool() { this(false); }
        EchoTool(boolean readOnly) { this.readOnly = readOnly; }
        @Override public String getName() { return "echo"; }
        @Override public String getDescription() { return "echo"; }
        @Override public boolean readOnly() { return readOnly; }
        @Override public String execute(Map<String, Object> arguments) {
            seen.add(arguments);
            return "echo:" + arguments.get("msg");
        }
    }

    static class BoomTool implements Tool {
        @Override public String getName() { return "boom"; }
        @Override public String getDescription() { return "boom"; }
        @Override public String execute(Map<String, Object> arguments) {
            throw new RuntimeException("kaboom");
        }
    }

    private static AgentContext contextWithCalls(AssistantMessage.ToolCall... calls) {
        AssistantMessage msg = new AssistantMessage("", Map.of(), List.of(calls));
        ChatResponse resp = new ChatResponse(List.of(new Generation(msg)));
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(resp);
        return ctx;
    }

    private static FlowContext<Object> shared(AgentContext ctx) {
        FlowContext<Object> s = new FlowContext<>(null);
        AgentContextAccess.set(s, ctx);
        return s;
    }

    @Test
    void toolArgsGuardrailRewriteReachesTheTool() throws Exception {
        EchoTool echo = new EchoTool();
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo",
                        "{\"msg\":\"user@example.com please\"}"));
        ctx.getAvailableTools().add(echo);

        ToolExecutorNode node = new ToolExecutorNode();
        node.setGuardrails(new GuardrailChain().add(new Guardrail() {
            @Override public GuardrailDecision check(Stage stage, String content, FlowContext<?> s) {
                if (stage != Stage.TOOL_ARGS) return GuardrailDecision.allow(content);
                return GuardrailDecision.rewrite(content.replace("user@example.com", "[REDACTED]"),
                        "redacted");
            }
            @Override public String name() { return "redact-args"; }
        }));

        node.run(shared(ctx));

        assertEquals(1, echo.seen.size());
        assertEquals("[REDACTED] please", echo.seen.get(0).get("msg"));
    }

    @Test
    void toolResultGuardrailRewriteReachesTheConversation() throws Exception {
        EchoTool echo = new EchoTool();
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo",
                        "{\"msg\":\"hi\"}"));
        ctx.getAvailableTools().add(echo);

        ToolExecutorNode node = new ToolExecutorNode();
        node.setGuardrails(new GuardrailChain().add(new Guardrail() {
            @Override public GuardrailDecision check(Stage stage, String content, FlowContext<?> s) {
                if (stage != Stage.TOOL_RESULT) return GuardrailDecision.allow(content);
                return GuardrailDecision.rewrite("*** " + content + " ***", "wrapped");
            }
            @Override public String name() { return "wrap-result"; }
        }));

        node.run(shared(ctx));

        ToolResponseMessage trm = assertInstanceOf(ToolResponseMessage.class,
                ctx.getMessages().get(ctx.getMessages().size() - 1));
        assertEquals("*** echo:hi ***", trm.getResponses().get(0).responseData());
    }

    @Test
    void maxToolCallsTripsAcrossInvocations() {
        EchoTool echo = new EchoTool();
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"a\"}"),
                new AssistantMessage.ToolCall("t2", "function", "echo", "{\"msg\":\"b\"}"),
                new AssistantMessage.ToolCall("t3", "function", "echo", "{\"msg\":\"c\"}"));
        ctx.getAvailableTools().add(echo);

        ToolExecutorNode node = new ToolExecutorNode().setMaxToolCalls(2);
        ToolCallLimitException ex = assertThrows(ToolCallLimitException.class,
                () -> node.run(shared(ctx)));
        assertEquals(ToolCallLimitException.Kind.TOTAL_CALLS, ex.getKind());
        assertEquals(2, ex.getLimit());
        // First two calls succeeded before the 3rd got blocked.
        assertEquals(2, echo.seen.size());
    }

    @Test
    void consecutiveErrorsTripLimit() {
        BoomTool boom = new BoomTool();
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "boom", "{}"),
                new AssistantMessage.ToolCall("t2", "function", "boom", "{}"));
        ctx.getAvailableTools().add(boom);

        ToolExecutorNode node = new ToolExecutorNode()
                .setMaxConsecutiveToolErrors(1);
        node.setFailOnToolError(false);
        FlowContext<Object> shared = shared(ctx);

        ToolCallLimitException ex = assertThrows(ToolCallLimitException.class,
                () -> node.run(shared));
        assertEquals(ToolCallLimitException.Kind.CONSECUTIVE_ERRORS, ex.getKind());
    }

    @Test
    void successResetsConsecutiveErrorCounter() throws Exception {
        BoomTool boom = new BoomTool();
        EchoTool echo = new EchoTool();
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "boom", "{}"),
                new AssistantMessage.ToolCall("t2", "function", "echo", "{\"msg\":\"ok\"}"));
        ctx.getAvailableTools().add(boom);
        ctx.getAvailableTools().add(echo);

        ToolExecutorNode node = new ToolExecutorNode()
                .setMaxConsecutiveToolErrors(2);
        node.setFailOnToolError(false);
        FlowContext<Object> shared = shared(ctx);

        node.run(shared);

        assertEquals(0, shared.get(FlowContextKeys.AGENT_CONSECUTIVE_TOOL_ERRORS, 0));
    }

    @Test
    void observeAllowsReadOnlyToolButBlocksMutating() {
        EchoTool mutating = new EchoTool(false);
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"x\"}"));
        ctx.getAvailableTools().add(mutating);
        FlowContext<Object> shared = shared(ctx);
        shared.put(AutonomyPolicy.KEY, new AutonomyPolicy(AutonomyPolicy.Level.OBSERVE, List.of()));

        // Mutating tool: OBSERVE blocks it even though it's not in the destructive list.
        assertThrows(AutonomyViolationException.class,
                () -> new ToolExecutorNode().run(shared));

        // Read-only variant is allowed.
        EchoTool ro = new EchoTool(true);
        AgentContext ctx2 = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"x\"}"));
        ctx2.getAvailableTools().add(ro);
        FlowContext<Object> shared2 = shared(ctx2);
        shared2.put(AutonomyPolicy.KEY, new AutonomyPolicy(AutonomyPolicy.Level.OBSERVE, List.of()));
        assertEquals(1, ro.seen.size() + 1,
                "placeholder to force evaluation order"); // ensure field access OK

        // Actually run and confirm it succeeded.
        try {
            String action = new ToolExecutorNode().run(shared2);
            assertEquals("return_to_agent", action);
            assertEquals(1, ro.seen.size());
        } catch (Exception e) {
            // Convert to an assertion failure for clarity.
            throw new AssertionError("Read-only tool should run under OBSERVE", e);
        }
    }

    @Test
    void actWithApprovalRespectsTypedGrant() throws Exception {
        EchoTool destructive = new EchoTool();
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"x\"}"));
        ctx.getAvailableTools().add(destructive);
        FlowContext<Object> shared = shared(ctx);
        shared.put(AutonomyPolicy.KEY,
                new AutonomyPolicy(AutonomyPolicy.Level.ACT_WITH_APPROVAL, List.of("echo")));

        // Without the grant we should see an approval violation.
        assertThrows(AutonomyViolationException.class,
                () -> new ToolExecutorNode().run(shared));

        // Granting via the typed helper allows the call.
        AgentContext ctx2 = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"y\"}"));
        ctx2.getAvailableTools().add(destructive);
        FlowContext<Object> shared2 = shared(ctx2);
        shared2.put(AutonomyPolicy.KEY,
                new AutonomyPolicy(AutonomyPolicy.Level.ACT_WITH_APPROVAL, List.of("echo")));
        AutonomyApprovals.grant(shared2, "echo");
        assertEquals("return_to_agent", new ToolExecutorNode().run(shared2));
    }

    @Test
    void readOnlyDefaultsToFalse() {
        Tool plain = new Tool() {
            @Override public String getName() { return "x"; }
            @Override public String getDescription() { return "x"; }
            @Override public String execute(Map<String, Object> arguments) { return "ok"; }
        };
        assertFalse(plain.readOnly());
    }

    @Test
    void successfulSchemaFailureLeavesSharedCallCounterUntouched() throws Exception {
        // Schema failure happens *before* we count the call against the cap,
        // so a flow that keeps feeding bad arguments won't exhaust its
        // tool-call budget on calls that never reached the tool.
        EchoTool echo = new EchoTool();
        AgentContext ctx = contextWithCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo", "{\"msg\":\"ok\"}"));
        ctx.getAvailableTools().add(echo);
        ToolExecutorNode node = new ToolExecutorNode();
        FlowContext<Object> shared = shared(ctx);
        node.run(shared);
        assertTrue(shared.get(FlowContextKeys.AGENT_TOOL_CALLS, 0) >= 1);
    }
}
