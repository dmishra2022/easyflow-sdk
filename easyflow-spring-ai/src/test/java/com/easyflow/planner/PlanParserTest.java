package com.easyflow.planner;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanParserTest {

    private final PlanParser parser = new PlanParser();

    @Test
    void testParseSimplePlan() {
        String planText = """
            GOAL: Research EV market
            STEP 1: plan_objectives | AgentNode | Define research objectives
            STEP 2: web_search | ToolExecutorNode | Search for data | tool: web_search
            STEP 3: write_report | AgentNode | Write final report
            EDGE 1: step1 -> step2 | default
            EDGE 2: step2 -> step3 | default
            """;

        FlowPlan plan = parser.parse(planText, "plan-1", "Research EV market");

        assertEquals("plan-1", plan.getId());
        assertEquals("Research EV market", plan.getGoal());
        assertEquals(3, plan.getSteps().size());
        assertEquals(2, plan.getEdges().size());

        // Verify step 1
        PlanStep step1 = plan.getSteps().get(0);
        assertEquals("plan_objectives", step1.getId());
        assertEquals("AgentNode", step1.getNodeType());
        assertEquals("Define research objectives", step1.getDescription());

        // Verify step 2 has tool
        PlanStep step2 = plan.getSteps().get(1);
        assertEquals("web_search", step2.getToolName());

        // Verify edges
        assertEquals("step1", plan.getEdges().get(0).getFrom());
        assertEquals("step2", plan.getEdges().get(0).getTo());
        assertEquals("default", plan.getEdges().get(0).getAction());
    }

    @Test
    void testParseEmptyPlan() {
        FlowPlan plan = parser.parse("", "plan-1", "Test goal");
        assertNotNull(plan);
        assertTrue(plan.getSteps().isEmpty());
        assertTrue(plan.getEdges().isEmpty());
    }

    @Test
    void testParsePlanWithOnlySteps() {
        String planText = """
            GOAL: Simple goal
            STEP 1: step1 | AgentNode | First step
            STEP 2: step2 | ToolExecutorNode | Second step | tool: my_tool
            """;

        FlowPlan plan = parser.parse(planText, "plan-1", "Simple goal");
        assertEquals(2, plan.getSteps().size());
        assertTrue(plan.getEdges().isEmpty());
        assertEquals("my_tool", plan.getSteps().get(1).getToolName());
    }
}
