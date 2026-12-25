package com.easyflow.agent;

import com.easyflow.core.FlowContext;
import com.easyflow.exception.ToolExecutionException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the real per-tool-call dispatch inside {@link ToolExecutorNode}:
 * every tool call reported by the LLM is routed to its matching
 * {@link Tool}, arguments are parsed from JSON, and a
 * {@link ToolResponseMessage} is appended to the conversation.
 */
class ToolExecutorNodeDispatchTest {

    static class EchoTool implements Tool {
        final List<Map<String, Object>> seen = new ArrayList<>();
        @Override public String getName() { return "echo"; }
        @Override public String getDescription() { return "echo"; }
        @Override public String execute(Map<String, Object> arguments) {
            seen.add(arguments);
            return "echo:" + arguments.get("msg");
        }
    }

    static class AddTool implements Tool {
        @Override public String getName() { return "add"; }
        @Override public String getDescription() { return "add"; }
        @Override public String execute(Map<String, Object> arguments) {
            int a = ((Number) arguments.get("a")).intValue();
            int b = ((Number) arguments.get("b")).intValue();
            return Integer.toString(a + b);
        }
    }

    private static AgentContext contextWithToolCalls(AssistantMessage.ToolCall... calls) {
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
    void dispatchesEveryToolCallInOrder() throws Exception {
        EchoTool echo = new EchoTool();
        AddTool add = new AddTool();

        AgentContext ctx = contextWithToolCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo",
                        "{\"msg\":\"hi\"}"),
                new AssistantMessage.ToolCall("t2", "function", "add",
                        "{\"a\":2,\"b\":3}"));
        ctx.getAvailableTools().add(echo);
        ctx.getAvailableTools().add(add);

        ToolExecutorNode node = new ToolExecutorNode();
        String action = node.run(shared(ctx));

        assertEquals("return_to_agent", action);
        assertEquals(1, echo.seen.size());
        assertEquals("hi", echo.seen.get(0).get("msg"));

        // Last message appended should be a ToolResponseMessage with 2 entries
        Message last = ctx.getMessages().get(ctx.getMessages().size() - 1);
        assertEquals(MessageType.TOOL, last.getMessageType());
        ToolResponseMessage trm = assertInstanceOf(ToolResponseMessage.class, last);
        List<ToolResponseMessage.ToolResponse> responses = trm.getResponses();
        assertEquals(2, responses.size());
        assertEquals("t1", responses.get(0).id());
        assertEquals("echo:hi", responses.get(0).responseData());
        assertEquals("t2", responses.get(1).id());
        assertEquals("5", responses.get(1).responseData());
    }

    @Test
    void missingToolIsReportedAsErrorResponseByDefault() throws Exception {
        AgentContext ctx = contextWithToolCalls(
                new AssistantMessage.ToolCall("x", "function", "nope", "{}"));
        // no tools registered
        ToolExecutorNode node = new ToolExecutorNode();
        String action = node.run(shared(ctx));

        // No successful execution -> "default"
        assertEquals("default", action);
        Message last = ctx.getMessages().get(ctx.getMessages().size() - 1);
        ToolResponseMessage trm = assertInstanceOf(ToolResponseMessage.class, last);
        assertTrue(trm.getResponses().get(0).responseData().contains("not registered"));
    }

    @Test
    void missingToolThrowsWhenFailOnMissingToolEnabled() {
        AgentContext ctx = contextWithToolCalls(
                new AssistantMessage.ToolCall("x", "function", "nope", "{}"));
        ToolExecutorNode node = new ToolExecutorNode();
        node.setFailOnMissingTool(true);

        assertThrows(ToolExecutionException.class, () -> node.run(shared(ctx)));
    }

    @Test
    void toolFailureBubblesByDefault() {
        Tool failing = new Tool() {
            @Override public String getName() { return "boom"; }
            @Override public String getDescription() { return "x"; }
            @Override public String execute(Map<String, Object> arguments) {
                throw new RuntimeException("kaboom");
            }
        };
        AgentContext ctx = contextWithToolCalls(
                new AssistantMessage.ToolCall("x", "function", "boom", "{}"));
        ctx.getAvailableTools().add(failing);

        ToolExecutorNode node = new ToolExecutorNode();
        assertThrows(ToolExecutionException.class, () -> node.run(shared(ctx)));
    }

    @Test
    void noToolCallsOnLastResponseReturnsDefault() throws Exception {
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(new ChatResponse(
                List.of(new Generation(new AssistantMessage("plain reply")))));
        ToolExecutorNode node = new ToolExecutorNode();

        String action = node.run(shared(ctx));
        assertEquals("default", action);
        assertTrue(ctx.getMessages().isEmpty());
    }

    @Test
    void malformedArgumentsFallBackToRawString() throws Exception {
        EchoTool echo = new EchoTool();
        AgentContext ctx = contextWithToolCalls(
                new AssistantMessage.ToolCall("t1", "function", "echo",
                        "this is not json"));
        ctx.getAvailableTools().add(echo);

        ToolExecutorNode node = new ToolExecutorNode();
        node.run(shared(ctx));

        assertEquals(1, echo.seen.size());
        assertEquals("this is not json", echo.seen.get(0).get("_raw"));
    }

    @Test
    void dispatchFailureFlagsHaveSensibleDefaults() {
        ToolExecutorNode node = new ToolExecutorNode();
        assertNotNull(node);
        assertFalse(node.isFailOnMissingTool());
        assertTrue(node.isFailOnToolError());
    }
}
