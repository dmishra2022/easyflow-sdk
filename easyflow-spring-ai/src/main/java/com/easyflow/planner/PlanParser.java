package com.easyflow.planner;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses LLM-generated plan text into a structured {@link FlowPlan}.
 *
 * <p>Expected LLM output format (flexible):</p>
 * <pre>
 *   GOAL: Research EV charging market
 *   STEP 1: plan_research | AgentNode | Define research objectives and scope
 *   STEP 2: web_search | ToolExecutorNode | Search for competitor data | tool: web_search
 *   STEP 3: analyze_competitors | ToolExecutorNode | Analyze competitor pricing | tool: competitor_analysis
 *   STEP 4: write_report | AgentNode | Compile findings into report
 *   EDGE 1: step1 -> step2 | default
 *   EDGE 2: step2 -> step3 | default
 *   EDGE 3: step3 -> step4 | default
 * </pre>
 */
public class PlanParser {

    private static final Pattern STEP_PATTERN =
        Pattern.compile("STEP\\s+(\\d+)\\s*:\\s*(\\S+)\\s*\\|\\s*(\\S+)\\s*\\|\\s*(.*?)(?:\\s*\\|\\s*tool:\\s*(\\S+))?$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern EDGE_PATTERN =
        Pattern.compile("EDGE\\s+(\\d+)\\s*:\\s*(\\S+)\\s*->\\s*(\\S+)(?:\\s*\\|\\s*(\\S+))?$",
            Pattern.CASE_INSENSITIVE);

    /**
     * Parse LLM output text into a {@link FlowPlan}.
     */
    public FlowPlan parse(String planText, String flowId, String goal) {
        FlowPlan plan = new FlowPlan(flowId, goal);
        plan.setDescription("Generated plan for: " + goal);

        List<PlanStep> steps = new ArrayList<>();
        List<PlanEdge> edges = new ArrayList<>();

        String[] lines = planText.split("\\n");
        for (String line : lines) {
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }

            Matcher stepMatcher = STEP_PATTERN.matcher(line);
            if (stepMatcher.matches()) {
                PlanStep step = new PlanStep();
                step.setId(stepMatcher.group(2));
                step.setName(stepMatcher.group(2));
                step.setDescription(stepMatcher.group(4));
                step.setNodeType(stepMatcher.group(3));
                if (stepMatcher.group(5) != null) {
                    step.setToolName(stepMatcher.group(5));
                }
                steps.add(step);
                continue;
            }

            Matcher edgeMatcher = EDGE_PATTERN.matcher(line);
            if (edgeMatcher.matches()) {
                PlanEdge edge = new PlanEdge();
                edge.setFrom(edgeMatcher.group(2));
                edge.setTo(edgeMatcher.group(3));
                edge.setAction(edgeMatcher.group(4) != null ? edgeMatcher.group(4) : "default");
                edges.add(edge);
            }
        }

        plan.setSteps(steps);
        plan.setEdges(edges);
        return plan;
    }
}
