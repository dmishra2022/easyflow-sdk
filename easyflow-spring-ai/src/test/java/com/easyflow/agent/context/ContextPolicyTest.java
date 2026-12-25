package com.easyflow.agent.context;

import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behaviour pins for {@link ContextPolicy} built-ins.
 */
class ContextPolicyTest {

    @Test
    void keepAllIsIdentityOnContent() {
        List<Message> history = new ArrayList<>(List.of(
                new SystemMessage("be nice"),
                new UserMessage("hi"),
                new AssistantMessage("hello")));
        List<Message> out = ContextPolicy.keepAll().prepare(history, new FlowContext<>(null));
        assertEquals(3, out.size());
    }

    @Test
    void slidingWindowKeepsSystemAndLastN() {
        List<Message> history = new ArrayList<>(List.of(
                new SystemMessage("sys"),
                new UserMessage("1"),
                new AssistantMessage("a"),
                new UserMessage("2"),
                new AssistantMessage("b"),
                new UserMessage("3")));
        List<Message> out = ContextPolicy.slidingWindow(2).prepare(history, new FlowContext<>(null));
        assertEquals(3, out.size()); // system + last 2
        assertEquals("sys", out.get(0).getText());
        assertEquals("b", out.get(1).getText());
        assertEquals("3", out.get(2).getText());
    }

    @Test
    void tokenBudgetKeepsSystemAndDropsOldestFirst() {
        // Each "x" is 1 char -> 1 token minimum (chars/4 with +3 rounding).
        List<Message> history = new ArrayList<>();
        history.add(new SystemMessage("system message")); // ~4 tokens
        for (int i = 0; i < 20; i++) history.add(new UserMessage("question " + i));

        List<Message> out = ContextPolicy
                .tokenBudget(20, TokenCounter.heuristic())
                .prepare(history, new FlowContext<>(null));

        assertEquals("system message", out.get(0).getText(),
                "system message must survive even under tight budget");
        assertTrue(out.size() < history.size(),
                "token-budget policy must have dropped something");
        // Last message is always kept.
        assertEquals("question 19", out.get(out.size() - 1).getText());
    }

    @Test
    void invariantsDropOrphanedToolResponses() {
        // Drop the assistant tool-call message; the orphaned tool response
        // should also be removed by the invariants pass.
        AssistantMessage.ToolCall tc = new AssistantMessage.ToolCall("t1", "function", "echo", "{}");
        AssistantMessage withTools = new AssistantMessage("let me call echo", Map.of(), List.of(tc));
        ToolResponseMessage toolResp = new ToolResponseMessage(List.of(
                new ToolResponseMessage.ToolResponse("t1", "echo", "echoed")));

        List<Message> history = new ArrayList<>(List.of(
                new SystemMessage("sys"),
                new UserMessage("q1"),
                new UserMessage("q2"),
                withTools,
                toolResp,
                new UserMessage("q3"),
                new UserMessage("q4"),
                new UserMessage("q5")));

        // sliding window of 3 keeps: [sys, q4, q5, toolResp?] — wait, n=3 keeps last 3
        List<Message> out = ContextPolicy.slidingWindow(3)
                .prepare(history, new FlowContext<>(null));

        // Among the kept items there should be no orphan tool-response.
        for (Message m : out) {
            if (m instanceof ToolResponseMessage trm) {
                for (ToolResponseMessage.ToolResponse r : trm.getResponses()) {
                    // The parent was dropped by the window; invariant should have dropped this too.
                    boolean parentPresent = out.stream()
                            .filter(x -> x instanceof AssistantMessage am && am.hasToolCalls())
                            .anyMatch(am -> ((AssistantMessage) am).getToolCalls().stream()
                                    .anyMatch(c -> r.id() != null && r.id().equals(c.id())));
                    assertTrue(parentPresent, "orphan tool response must be dropped");
                }
            }
        }
    }

    @Test
    void invariantsDropOrphanedAssistantToolCall() {
        AssistantMessage.ToolCall tc = new AssistantMessage.ToolCall("t1", "function", "echo", "{}");
        AssistantMessage withTools = new AssistantMessage("let me call echo", Map.of(), List.of(tc));
        // tool response omitted on purpose
        List<Message> history = new ArrayList<>(List.of(withTools));
        List<Message> out = ContextPolicy.keepAll().prepare(history, new FlowContext<>(null));
        // keepAll bypasses Invariants, so test the invariants invariant directly
        // via a sliding window that keeps everything we started with.
        out = ContextPolicy.slidingWindow(10).prepare(history, new FlowContext<>(null));
        assertFalse(out.stream().anyMatch(m -> m instanceof AssistantMessage am && am.hasToolCalls()),
                "assistant tool-call without a paired tool response must be dropped");
    }

    @Test
    void tokenCounterHeuristicFloorsAtOne() {
        TokenCounter t = TokenCounter.heuristic();
        assertTrue(t.tokensFor(new UserMessage("")) >= 1);
        assertTrue(t.tokensFor(new UserMessage("a")) >= 1);
        // A longer string gets proportionally more tokens.
        assertTrue(t.tokensFor(new UserMessage("x".repeat(100)))
                > t.tokensFor(new UserMessage("x")));
    }

    @Test
    void keepAllReturnsNewListEachCall() {
        List<Message> history = new ArrayList<>(List.of(new UserMessage("hi")));
        ContextPolicy policy = ContextPolicy.keepAll();
        List<Message> a = policy.prepare(history, new FlowContext<>(null));
        List<Message> b = policy.prepare(history, new FlowContext<>(null));
        assertFalse(a == b, "keepAll should hand out a fresh copy");
        // Mutating one doesn't mutate the other.
        a.add(new UserMessage("x"));
        assertEquals(1, b.size());
        // Sanity: the original wasn't mutated either.
        assertEquals(1, history.size());
        // keepAll preserved the same message instance.
        assertSame(history.get(0), b.get(0));
    }
}
