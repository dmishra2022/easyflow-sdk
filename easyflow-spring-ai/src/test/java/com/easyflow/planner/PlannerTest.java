package com.easyflow.planner;

import com.easyflow.core.Flow;
import com.easyflow.core.Node;
import com.easyflow.agent.Tool;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class PlannerTest {

    private static class TestTool implements Tool {
        @Override
        public String getName() { return "test_tool"; }
        @Override
        public String getDescription() { return "A test tool"; }
        @Override
        public String execute(Map<String, Object> arguments) throws Exception {
            return "result";
        }
    }

    @Test
    void testPlannerConstruction() {
        ChatClient mockChatClient = null;
        Planner planner = new Planner(mockChatClient);
        assertNotNull(planner);
    }

    @Test
    void testRegisterTool() {
        ChatClient mockChatClient = null;
        Planner planner = new Planner(mockChatClient);
        TestTool tool = new TestTool();
        planner.registerTool("test_tool", tool);
        // Tool registration should not throw
    }

    @Test
    void testPlanBuildsFlow() {
        ChatClient mockChatClient = null;
        Planner planner = new Planner(mockChatClient);

        Flow flow = planner.plan("Research EV charging market in Europe");

        assertNotNull(flow);
        assertNotNull(flow.getStartNode());
    }

    /* java.util.Map import for Tool.execute signature */
    private java.util.Map<String, Object> emptyMap() {
        return java.util.Collections.emptyMap();
    }
}
