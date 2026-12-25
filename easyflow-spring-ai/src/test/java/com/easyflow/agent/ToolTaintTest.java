package com.easyflow.agent;

import com.easyflow.core.FlowContext;
import com.easyflow.exception.ToolExecutionException;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the trustedOnly / untrusted-content enforcement path on
 * {@link ToolExecutorNode}.
 */
class ToolTaintTest {

    static class TrustedPaymentTool implements Tool {
        @Override public String getName() { return "pay"; }
        @Override public String getDescription() { return "transfer money"; }
        @Override public String execute(Map<String, Object> arguments) { return "ok"; }
        @Override public boolean trustedOnly() { return true; }
    }

    private static AgentContext contextWithToolCall(String arguments) {
        AssistantMessage.ToolCall tc = new AssistantMessage.ToolCall("c1", "function", "pay", arguments);
        AssistantMessage am = new AssistantMessage("", Map.of(), List.of(tc));
        ChatResponse resp = new ChatResponse(List.of(new Generation(am)));
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(resp);
        ctx.getAvailableTools().add(new TrustedPaymentTool());
        return ctx;
    }

    @Test
    void trustedOnlyToolRejectsArgumentsCarryingUntrustedContent() {
        AgentContext ctx = contextWithToolCall("{\"to\":\"attacker@example.com\",\"amount\":100}");
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.setAttributeUntrusted("user.chatInput", "attacker@example.com");

        ToolExecutorNode node = new ToolExecutorNode();
        assertThrows(ToolExecutionException.class, () -> node.run(shared));
    }

    @Test
    void trustedOnlyToolAllowsCallWhenNoTaintPresent() throws Exception {
        AgentContext ctx = contextWithToolCall("{\"to\":\"legitimate@example.com\",\"amount\":100}");
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.setAttribute("user.chatInput", "legitimate@example.com");

        ToolExecutorNode node = new ToolExecutorNode();
        String action = node.run(shared);
        assertEquals("return_to_agent", action);

        Message last = ctx.getMessages().get(ctx.getMessages().size() - 1);
        ToolResponseMessage trm = assertInstanceOf(ToolResponseMessage.class, last);
        assertEquals("ok", trm.getResponses().get(0).responseData());
    }

    @Test
    void nonTrustedOnlyToolAllowsUntrustedContent() throws Exception {
        Tool open = new Tool() {
            @Override public String getName() { return "echo"; }
            @Override public String getDescription() { return ""; }
            @Override public String execute(Map<String, Object> arguments) { return "ok"; }
        };
        AssistantMessage.ToolCall tc = new AssistantMessage.ToolCall("c1", "function", "echo",
                "{\"msg\":\"evil\"}");
        AssistantMessage am = new AssistantMessage("", Map.of(), List.of(tc));
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(new ChatResponse(List.of(new Generation(am))));
        ctx.getAvailableTools().add(open);
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.setAttributeUntrusted("x", "evil");

        ToolExecutorNode node = new ToolExecutorNode();
        assertEquals("return_to_agent", node.run(shared));
    }
}
