package com.easyflow.harness;

import com.easyflow.agent.Tool;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.tool.ToolInvocationContext;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Wraps an {@link AgentHarness} as a {@link Tool} so an orchestrator
 * agent can delegate to it the same way it calls any other tool.
 *
 * <p>The tool accepts a single {@code "input"} string argument — the
 * text the sub-agent should process — and returns its
 * {@link AgentResult#finalText()} as the tool response. When the
 * sub-agent terminates on a non-success {@link StopReason} the response
 * is a short string describing the failure so the orchestrator agent
 * can decide how to react without losing its place in the conversation.</p>
 *
 * <p>Cost automatically rolls up because the sub-agent runs on the same
 * shared {@link FlowContext} and writes to
 * {@link FlowContextKeys#COST_SPENT_CENTS}. Delegation depth is bounded
 * by {@link Limits#maxDelegationDepth()}; exceeding it short-circuits
 * the sub-run with {@link StopReason#ERROR}.</p>
 */
public final class HarnessAgentTool implements Tool {

    private static final String DEFAULT_SCHEMA = """
            {
              "type": "object",
              "properties": {
                "input": {
                  "type": "string",
                  "description": "The question or task for the sub-agent."
                }
              },
              "required": ["input"]
            }
            """;

    private final AgentHarness harness;
    private final String name;
    private final String description;
    private final String schema;

    HarnessAgentTool(AgentHarness harness, String name, String description) {
        this.harness = Objects.requireNonNull(harness, "harness");
        this.name = Objects.requireNonNull(name, "name");
        this.description = Objects.requireNonNullElse(description,
                "Delegate a task to the " + name + " sub-agent.");
        this.schema = DEFAULT_SCHEMA;
    }

    @Override
    public String getName() { return name; }

    @Override
    public String getDescription() { return description; }

    @Override
    public String argumentSchema() { return schema; }

    @Override
    public String execute(Map<String, Object> arguments) throws Exception {
        return execute(arguments, ToolInvocationContext.empty());
    }

    @Override
    public String execute(Map<String, Object> arguments,
                          ToolInvocationContext invocation) throws Exception {
        String input = arguments != null && arguments.get("input") != null
                ? String.valueOf(arguments.get("input")) : "";
        FlowContext<?> shared = Node.currentFlowContext();
        AgentResult result;
        if (shared != null) {
            // Share the parent's FlowContext so cost rolls up and audit
            // lines stay correlated.
            AgentRequest request = AgentRequest.of(input)
                    .actor(invocation.actorId().orElse(null),
                            invocation.scopes().isEmpty() ? null
                                    : List.copyOf(invocation.scopes()))
                    .tenant(invocation.tenantId().orElse(null))
                    .correlation(invocation.correlationId().orElse(null))
                    .caseId(invocation.caseId().orElse(null))
                    .build();
            result = harness.runOn(request, shared,
                    shared.get(FlowContextKeys.FLOW_ID));
        } else {
            result = harness.run(input);
        }
        return summariseForTool(result);
    }

    private static String summariseForTool(AgentResult result) {
        if (result.isSuccess()) return result.finalText();
        return "[" + result.stopReason().name() + "] "
                + (result.finalText() != null ? result.finalText() : "");
    }
}
