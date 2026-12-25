package com.easyflow.agent;

import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class AgentOrchestrationTest {

    static class MockAgentNode extends Node<AgentContext, Boolean> {
        int runs = 0;

        @Override
        public AgentContext prep(FlowContext<?> shared) {
            return (AgentContext) shared.getAttribute("agentContext");
        }

        @Override
        public Boolean exec(AgentContext context) throws Exception {
            runs++;
            // Simulate generation: first run requires a tool, second run is finished.
            return runs <= 1;
        }

        @Override
        public String post(FlowContext<?> shared, AgentContext context, Boolean needsTool) {
            if (needsTool) {
                return "call_tool";
            }
            return "default";
        }
    }

    static class MockToolExecutorNode extends Node<AgentContext, Boolean> {
        @Override
        public AgentContext prep(FlowContext<?> shared) {
            return (AgentContext) shared.getAttribute("agentContext");
        }

        @Override
        public Boolean exec(AgentContext context) throws Exception {
            context.getVariables().put("toolExecuted", true);
            return true;
        }

        @Override
        public String post(FlowContext<?> shared, AgentContext context, Boolean execRes) {
            return "return_to_agent";
        }
    }

    @Test
    void testAgentToolLoop() throws Exception {
        FlowContext<Object> sharedContext = new FlowContext<>(null);
        AgentContext agentContext = new AgentContext();
        sharedContext.setAttribute("agentContext", agentContext);

        MockAgentNode agentNode = new MockAgentNode();
        MockToolExecutorNode toolNode = new MockToolExecutorNode();

        // Configure the graph routing:
        // Agent --("call_tool")--> Tool
        // Tool --("return_to_agent")--> Agent
        // Agent --("default")--> (Ends execution)
        agentNode.next(toolNode, "call_tool");
        toolNode.next(agentNode, "return_to_agent");

        Flow flow = new Flow(agentNode);
        flow.run(sharedContext);

        // Verify the logic
        assertTrue((Boolean) agentContext.getVariables().get("toolExecuted"));
        assertEquals(2, agentNode.runs);
    }
}
