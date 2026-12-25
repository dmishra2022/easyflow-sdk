package com.easyflow.agent;

import com.easyflow.autonomy.AutonomyPolicy;
import com.easyflow.autonomy.AutonomyViolationException;
import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AutonomyPolicyTest {

    static class DeleteTool implements Tool {
        @Override public String getName() { return "delete"; }
        @Override public String getDescription() { return "destroys stuff"; }
        @Override public String execute(Map<String, Object> arguments) { return "deleted"; }
    }

    private static AgentContext contextWithDeleteCall() {
        AssistantMessage.ToolCall tc = new AssistantMessage.ToolCall(
                "c1", "function", "delete", "{\"id\":\"x\"}");
        AssistantMessage msg = new AssistantMessage("", Map.of(), List.of(tc));
        AgentContext ctx = new AgentContext();
        ctx.setLastResponse(new ChatResponse(List.of(new Generation(msg))));
        ctx.getAvailableTools().add(new DeleteTool());
        return ctx;
    }

    @Test
    void observeLevelBlocksDestructiveTool() {
        AgentContext ctx = contextWithDeleteCall();
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(AutonomyPolicy.KEY, AutonomyPolicy.actWithApproval(List.of("delete"))); // destructive known
        shared.put(AutonomyPolicy.KEY, new AutonomyPolicy(AutonomyPolicy.Level.OBSERVE, List.of("delete")));

        ToolExecutorNode node = new ToolExecutorNode();
        assertThrows(AutonomyViolationException.class, () -> node.run(shared));
    }

    @Test
    void actWithApprovalRequiresExplicitApproval() {
        AgentContext ctx = contextWithDeleteCall();
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(AutonomyPolicy.KEY, AutonomyPolicy.actWithApproval(List.of("delete")));

        ToolExecutorNode node = new ToolExecutorNode();
        assertThrows(AutonomyViolationException.class, () -> node.run(shared));
    }

    @Test
    void actWithApprovalAllowsWhenApproved() throws Exception {
        AgentContext ctx = contextWithDeleteCall();
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(AutonomyPolicy.KEY, AutonomyPolicy.actWithApproval(List.of("delete")));
        shared.setAttribute("easyflow.autonomy.approved.delete", true);

        ToolExecutorNode node = new ToolExecutorNode();
        assertEquals("return_to_agent", node.run(shared));
    }

    @Test
    void fullAutonomyAllowsEverything() throws Exception {
        AgentContext ctx = contextWithDeleteCall();
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContextAccess.set(shared, ctx);
        shared.put(AutonomyPolicy.KEY, AutonomyPolicy.fullAutonomy());

        ToolExecutorNode node = new ToolExecutorNode();
        assertEquals("return_to_agent", node.run(shared));
    }
}
