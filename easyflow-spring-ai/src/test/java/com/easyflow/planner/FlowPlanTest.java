package com.easyflow.planner;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlowPlanTest {

    @Test
    void testCreationAndGetters() {
        FlowPlan plan = new FlowPlan("plan-1", "Research EV market");
        plan.setDescription("Market research plan");

        PlanStep step = new PlanStep("s1", "search", "Search web", "ToolExecutorNode");
        plan.addStep(step);

        PlanEdge edge = new PlanEdge();
        edge.setFrom("s1");
        edge.setTo("s2");
        edge.setAction("default");
        plan.addEdge(edge);

        assertEquals("plan-1", plan.getId());
        assertEquals("Research EV market", plan.getGoal());
        assertEquals("Market research plan", plan.getDescription());
        assertEquals(1, plan.getSteps().size());
        assertEquals(1, plan.getEdges().size());
        assertEquals("s1", plan.getSteps().get(0).getId());
        assertEquals("s1", plan.getEdges().get(0).getFrom());
        assertEquals("s2", plan.getEdges().get(0).getTo());
    }

    @Test
    void testSetters() {
        FlowPlan plan = new FlowPlan();
        plan.setId("plan-2");
        plan.setGoal("Analyze competitors");
        plan.setDescription("Competitor analysis plan");

        assertEquals("plan-2", plan.getId());
        assertEquals("Analyze competitors", plan.getGoal());
        assertEquals("Competitor analysis plan", plan.getDescription());
    }
}
