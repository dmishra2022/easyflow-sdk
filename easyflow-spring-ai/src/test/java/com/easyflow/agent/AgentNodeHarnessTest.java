package com.easyflow.agent;

import com.easyflow.budget.BudgetExceededException;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.exception.AgentTurnLimitException;
import com.easyflow.guardrail.Guardrail;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.guardrail.GuardrailDecision;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 1 behaviour pins for {@link AgentNode}:
 * <ul>
 *   <li>PROMPT guardrail rewrites reach the model.</li>
 *   <li>RESPONSE guardrail rewrites replace the appended assistant
 *       message text while preserving tool calls.</li>
 *   <li>{@link AgentNode#setMaxTurns(int)} routes on
 *       {@link AgentNode#ACTION_MAX_TURNS} when a successor exists and
 *       throws {@link AgentTurnLimitException} otherwise.</li>
 *   <li>Budget pre-check treats a missing {@code COST_SPENT_CENTS} as 0.</li>
 * </ul>
 */
class AgentNodeHarnessTest {

    /** Build a deep-stub ChatClient that returns {@code responses} in order. */
    private static ChatClient scripted(List<ChatResponse> responses) {
        ChatClient cc = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        AtomicInteger idx = new AtomicInteger();
        when(cc.prompt().messages(any(List.class)).call().chatResponse())
                .thenAnswer(inv -> responses.get(
                        Math.min(idx.getAndIncrement(), responses.size() - 1)));
        return cc;
    }

    @Test
    @SuppressWarnings("unchecked")
    void promptGuardrailRewriteReachesTheModel() throws Exception {
        ChatResponse ok = new ChatResponse(List.of(new Generation(new AssistantMessage("done"))));
        ChatClient cc = scripted(List.of(ok));

        AgentNode agent = new AgentNode(cc);
        agent.setGuardrails(new GuardrailChain().add(new Guardrail() {
            @Override public GuardrailDecision check(Stage stage, String content, FlowContext<?> s) {
                if (stage != Stage.PROMPT) return GuardrailDecision.allow(content);
                return GuardrailDecision.rewrite(
                        content.replace("alice@example.com", "[REDACTED]"), "redacted");
            }
            @Override public String name() { return "redact"; }
        }));

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("please email alice@example.com"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        agent.run(shared);

        ArgumentCaptor<List> msgCaptor = ArgumentCaptor.forClass(List.class);
        verify(cc.prompt(), atLeastOnce()).messages(msgCaptor.capture());
        List<Message> sent = msgCaptor.getValue();
        UserMessage first = (UserMessage) sent.get(0);
        assertEquals("please email [REDACTED]", first.getText());
    }

    @Test
    void responseGuardrailRewriteReplacesAppendedAssistantMessage() throws Exception {
        AssistantMessage raw = new AssistantMessage("your SSN is 123-45-6789");
        ChatResponse response = new ChatResponse(List.of(new Generation(raw)));
        ChatClient cc = scripted(List.of(response));

        AgentNode agent = new AgentNode(cc);
        agent.setGuardrails(new GuardrailChain().add(new Guardrail() {
            @Override public GuardrailDecision check(Stage stage, String content, FlowContext<?> s) {
                if (stage != Stage.RESPONSE) return GuardrailDecision.allow(content);
                return GuardrailDecision.rewrite(
                        content.replace("123-45-6789", "[REDACTED]"), "redacted");
            }
            @Override public String name() { return "pii"; }
        }));

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("tell me"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        agent.run(shared);

        Message appended = ctx.getMessages().get(ctx.getMessages().size() - 1);
        assertEquals("your SSN is [REDACTED]", appended.getText());
    }

    @Test
    void responseGuardrailRewritePreservesToolCalls() throws Exception {
        AssistantMessage withTools = new AssistantMessage(
                "my SSN is 123-45-6789", Map.of(),
                List.of(new AssistantMessage.ToolCall("x", "function", "noop", "{}")));
        ChatResponse response = new ChatResponse(List.of(new Generation(withTools)));
        ChatClient cc = scripted(List.of(response));

        AgentNode agent = new AgentNode(cc);
        agent.setGuardrails(new GuardrailChain().add(new Guardrail() {
            @Override public GuardrailDecision check(Stage stage, String content, FlowContext<?> s) {
                if (stage != Stage.RESPONSE) return GuardrailDecision.allow(content);
                return GuardrailDecision.rewrite(
                        content.replace("123-45-6789", "[REDACTED]"), "redacted");
            }
            @Override public String name() { return "pii"; }
        }));

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("tell me"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        agent.run(shared);

        AssistantMessage appended = (AssistantMessage) ctx.getMessages().get(ctx.getMessages().size() - 1);
        assertEquals("my SSN is [REDACTED]", appended.getText());
        assertTrue(appended.hasToolCalls(), "tool calls must survive the rewrite");
        assertEquals("noop", appended.getToolCalls().get(0).name());
    }

    /** Sink node that records whether it was reached. */
    static class SinkNode extends Node<Object, Object> {
        volatile boolean ran;
        SinkNode(String name) { super(1, 0); setName(name); }
        @Override public Object prep(FlowContext<?> shared) { return null; }
        @Override public Object exec(Object prepRes) { ran = true; return null; }
        @Override public String post(FlowContext<?> shared, Object p, Object e) { return "default"; }
    }

    @Test
    void maxTurnsRoutesToSuccessorWhenPresent() throws Exception {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("x"))));
        ChatClient cc = scripted(List.of(resp));

        AgentNode agent = new AgentNode(cc).setMaxTurns(1);
        SinkNode sink = new SinkNode("max-turns-sink");
        agent.next(sink, AgentNode.ACTION_MAX_TURNS);

        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("go"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(FlowContextKeys.AGENT_TURNS, 1); // already at the limit

        new Flow(agent).run(shared);

        assertTrue(sink.ran, "max_turns sink should have executed");
    }

    @Test
    void maxTurnsThrowsWhenNoSuccessor() {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("x"))));
        ChatClient cc = scripted(List.of(resp));

        AgentNode agent = new AgentNode(cc).setMaxTurns(1);
        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("go"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(FlowContextKeys.AGENT_TURNS, 1);

        assertThrows(AgentTurnLimitException.class, () -> agent.run(shared));
    }

    @Test
    void turnCounterIncrementsWhenLimitSet() throws Exception {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("x"))));
        ChatClient cc = scripted(List.of(resp));

        AgentNode agent = new AgentNode(cc).setMaxTurns(5);
        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("go"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);

        agent.run(shared);
        assertEquals(1, (int) shared.get(FlowContextKeys.AGENT_TURNS, 0));
    }

    @Test
    void budgetPreCheckTreatsMissingSpentAsZero() throws Exception {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("ok"))));
        ChatClient cc = scripted(List.of(resp));

        AgentNode agent = new AgentNode(cc);
        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("hi"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(FlowContextKeys.BUDGET_CENTS, 100L); // no COST_SPENT_CENTS yet

        // Should not throw.
        agent.run(shared);
    }

    @Test
    void budgetPreCheckBlocksWhenAlreadySpent() {
        ChatResponse resp = new ChatResponse(List.of(new Generation(new AssistantMessage("x"))));
        ChatClient cc = scripted(List.of(resp));

        AgentNode agent = new AgentNode(cc);
        AgentContext ctx = new AgentContext();
        ctx.getMessages().add(new UserMessage("hi"));
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(FlowContextKeys.BUDGET_CENTS, 100L);
        shared.put(FlowContextKeys.COST_SPENT_CENTS, 100L);

        assertThrows(BudgetExceededException.class, () -> agent.run(shared));
    }
}
