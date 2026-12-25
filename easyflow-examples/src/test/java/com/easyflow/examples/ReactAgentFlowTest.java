package com.easyflow.examples;

import com.easyflow.core.Flow;
import com.easyflow.core.Node;
import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentNode;
import com.easyflow.agent.Tool;
import com.easyflow.agent.ToolExecutorNode;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class ReactAgentFlowTest {

    private static class TestTool implements Tool {
        @Override
        public String getName() { return "test_tool"; }
        @Override
        public String getDescription() { return "A test tool"; }
        @Override
        public String execute(Map<String, Object> arguments) throws Exception {
            return "tool_result";
        }
    }

    @Test
    void testBuildReactAgentFlow() {
        ChatClient mockChatClient = null;
        AgentNode thinkNode = new AgentNode(mockChatClient);
        ToolExecutorNode toolNode = new ToolExecutorNode();

        Flow flow = ReactAgentFlow.build(thinkNode, toolNode);

        assertNotNull(flow);
        assertNotNull(flow.getStartNode());
    }

    @Test
    void testBuildWithToolFlow() {
        ChatClient mockChatClient = null;
        AgentNode thinkNode = new AgentNode(mockChatClient);
        ToolExecutorNode toolNode = new ToolExecutorNode();
        TestTool testTool = new TestTool();

        ReactAgentFlow.Prepared prepared =
                ReactAgentFlow.buildWithTool(thinkNode, toolNode, testTool);

        assertNotNull(prepared);
        assertNotNull(prepared.flow());
        assertNotNull(prepared.flow().getStartNode());
        assertEquals(1, prepared.agentContext().getAvailableTools().size());
        assertSame(testTool, prepared.agentContext().getAvailableTools().get(0));
    }

    @Test
    void testToolRegistration() {
        AgentContext context = new AgentContext();
        TestTool tool = new TestTool();
        context.getAvailableTools().add(tool);

        assertEquals(1, context.getAvailableTools().size());
        assertEquals("test_tool", context.getAvailableTools().get(0).getName());
    }
}
