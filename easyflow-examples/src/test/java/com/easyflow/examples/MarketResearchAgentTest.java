package com.easyflow.examples;

import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentContextAccess;
import com.easyflow.agent.Tool;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.planner.Planner;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarketResearchAgentTest {

    private static class MockTool implements Tool {
        @Override public String getName() { return "mock_tool"; }
        @Override public String getDescription() { return "A mock tool for testing"; }
        @Override public String execute(Map<String, Object> arguments) { return "mock_result"; }
    }

    @Test
    void testBuildMarketResearchFlow() {
        ChatClient mockChatClient = null;
        MarketResearchAgent marketResearch = new MarketResearchAgent(mockChatClient);

        Flow flow = marketResearch.build();
        assertNotNull(flow);
        assertNotNull(flow.getStartNode());
    }

    @Test
    void testBuildMarketResearchFlowWithGoal() {
        MarketResearchAgent marketResearch = new MarketResearchAgent(null);
        Flow flow = marketResearch.build("Research EV charging infrastructure in Europe");
        assertNotNull(flow);
        assertNotNull(flow.getStartNode());
    }

    @Test
    void plannerBindsExampleToolsToAgentContext() {
        MarketResearchAgent marketResearch = new MarketResearchAgent(null);
        Planner.PlannedFlow planned = marketResearch.plan("Research EV charging market");

        // The template plan references web_search, analyze_competitors,
        // analyze_sentiment -> all three tools should be auto-bound.
        assertEquals(3, planned.agentContext().getAvailableTools().size());
    }

    @Test
    void defaultToolsSurfacesTheThreeSampleTools() {
        assertEquals(3, MarketResearchAgent.defaultTools().size());
    }

    @Test
    void sharedContextCanCarryTypedAgentContext() {
        FlowContext<Object> shared = new FlowContext<>(null);
        AgentContext agentContext = new AgentContext();
        agentContext.getAvailableTools().add(new MockTool());
        AgentContextAccess.set(shared, agentContext);

        assertTrue(AgentContextAccess.isPresent(shared));
        assertEquals(1, AgentContextAccess.get(shared).getAvailableTools().size());
    }
}
