package com.easyflow.planner;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanStepTest {

    @Test
    void testCreationAndGetters() {
        PlanStep step = new PlanStep("step1", "web_search", "Search for market data", "ToolExecutorNode");
        step.setToolName("web_search");
        step.setNextAction("default");
        step.addConfig("timeout", 5000);

        assertEquals("step1", step.getId());
        assertEquals("web_search", step.getName());
        assertEquals("Search for market data", step.getDescription());
        assertEquals("ToolExecutorNode", step.getNodeType());
        assertEquals("web_search", step.getToolName());
        assertEquals("default", step.getNextAction());
        assertEquals(5000, step.getConfig().get("timeout"));
    }

    @Test
    void testSetters() {
        PlanStep step = new PlanStep();
        step.setId("s1");
        step.setName("analyze");
        step.setDescription("Analyze data");
        step.setNodeType("AgentNode");
        step.setToolName("analysis_tool");
        step.setNextAction("call_tool");

        assertEquals("s1", step.getId());
        assertEquals("analyze", step.getName());
        assertEquals("Analyze data", step.getDescription());
        assertEquals("AgentNode", step.getNodeType());
        assertEquals("analysis_tool", step.getToolName());
        assertEquals("call_tool", step.getNextAction());
    }
}
