package com.easyflow.planner;

import com.easyflow.agent.AgentContext;
import com.easyflow.agent.Tool;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that {@link Planner#planFlow(String)} binds every tool
 * referenced by a plan step onto the returned {@link AgentContext}.
 */
class PlannerToolBindingTest {

    static class StubTool implements Tool {
        private final String name;
        StubTool(String name) { this.name = name; }
        @Override public String getName() { return name; }
        @Override public String getDescription() { return "stub " + name; }
        @Override public String execute(Map<String, Object> arguments) { return "ok"; }
    }

    @Test
    void plannerAttachesEveryReferencedToolToAgentContext() {
        Planner planner = new Planner(null); // null ChatClient → template plan
        StubTool web = new StubTool("web_search");
        StubTool comp = new StubTool("analyze_competitors");
        StubTool sent = new StubTool("analyze_sentiment");
        StubTool unused = new StubTool("not_in_plan");

        planner.registerTool("web_search", web);
        planner.registerTool("analyze_competitors", comp);
        planner.registerTool("analyze_sentiment", sent);
        planner.registerTool("not_in_plan", unused);

        Planner.PlannedFlow planned = planner.planFlow("research market");

        assertNotNull(planned.flow());
        assertNotNull(planned.plan());
        List<Tool> bound = planned.agentContext().getAvailableTools();

        assertEquals(3, bound.size(),
                "only tools referenced by plan steps should be auto-bound");
        assertTrue(bound.contains(web));
        assertTrue(bound.contains(comp));
        assertTrue(bound.contains(sent));
    }

    @Test
    void templatePlanWithoutRegisteredToolsStillBuilds() {
        Planner planner = new Planner(null);
        Planner.PlannedFlow planned = planner.planFlow("do something");

        assertNotNull(planned.flow());
        assertNotNull(planned.flow().getStartNode());
        assertTrue(planned.agentContext().getAvailableTools().isEmpty());
    }

    @Test
    void registeredToolsAreReadableViaGetTools() {
        Planner planner = new Planner(null);
        StubTool tool = new StubTool("web_search");
        planner.registerTool("web_search", tool);

        assertSame(tool, planner.getTools().get("web_search"));
    }
}
