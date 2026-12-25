package com.easyflow.harness;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;

/**
 * Wraps an {@link AgentHarness} as a single flow node that runs the
 * harness inline on the surrounding {@link FlowContext}. The node reads
 * the user message from a configurable attribute slot (default
 * {@code "input"}) and stores the resulting {@link AgentResult} on
 * {@link AgentHarness#LAST_RESULT}.
 *
 * <p>Transitions:</p>
 * <ul>
 *   <li>{@code "completed"} — {@link StopReason#COMPLETED} or
 *       {@link StopReason#STOP_CONDITION}.</li>
 *   <li>{@code "max_turns"} — the inner loop exhausted its turn limit.</li>
 *   <li>{@code "needs_approval"} — a destructive tool call needs
 *       approval and the harness's {@link ApprovalHandler} chose to
 *       pause.</li>
 *   <li>{@code "blocked"} — any other non-success reason
 *       (budget / autonomy / guardrail / timeout / cancelled / error).</li>
 * </ul>
 */
public final class HarnessAgentNode extends Node<HarnessAgentNode.Prep, AgentResult> {

    private final AgentHarness harness;
    private final String inputAttribute;

    HarnessAgentNode(AgentHarness harness, String inputAttribute) {
        super(1, 0);
        this.harness = harness;
        this.inputAttribute = inputAttribute != null ? inputAttribute : "input";
        setName("harness:" + harness.getName());
    }

    public record Prep(String input, FlowContext<?> shared, String parentFlowId) {}

    @Override
    public Prep prep(FlowContext<?> shared) {
        Object raw = shared.getAttribute(inputAttribute);
        if (raw == null) {
            throw new IllegalStateException(
                    "HarnessAgentNode '" + getName() + "' requires attribute '"
                    + inputAttribute + "' on the shared context");
        }
        return new Prep(raw.toString(), shared,
                shared.get(FlowContextKeys.FLOW_ID));
    }

    @Override
    public AgentResult exec(Prep prep) {
        AgentRequest request = AgentRequest.of(prep.input())
                .actor(prep.shared().get(FlowContextKeys.ACTOR_ID),
                        prep.shared().get(FlowContextKeys.ACTOR_SCOPES))
                .tenant(prep.shared().get(FlowContextKeys.TENANT_ID))
                .correlation(prep.shared().get(FlowContextKeys.CORRELATION_ID))
                .caseId(prep.shared().get(FlowContextKeys.CASE_ID))
                .session(prep.shared().get(FlowContextKeys.SESSION_ID))
                .build();
        return harness.runOn(request, prep.shared(), prep.parentFlowId());
    }

    @Override
    public String post(FlowContext<?> shared, Prep prep, AgentResult result) {
        return switch (result.stopReason()) {
            case COMPLETED, STOP_CONDITION -> "completed";
            case MAX_TURNS -> "max_turns";
            case NEEDS_APPROVAL -> "needs_approval";
            default -> "blocked";
        };
    }
}
