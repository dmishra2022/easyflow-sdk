package com.easyflow.examples.leave.nodes;

import com.easyflow.agent.AgentContextAccess;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;
import com.easyflow.harness.AgentHarness;

/**
 * Bridges the reasoning phase to the approval + fulfilment phase.
 *
 * <p>Does two things:</p>
 * <ol>
 *   <li>Asserts a {@link LeaveCase} draft is present on the shared
 *       context — if the model never produced one, the flow routes to
 *       {@code "no_draft"} instead of hanging on the approval gate.</li>
 *   <li>Removes non-serializable transient keys left on the shared
 *       context by the reasoning phase — the Spring AI
 *       {@code AgentContext} and the harness's {@code LAST_RESULT}
 *       slot — so that the subsequent {@link
 *       com.easyflow.persistence.jdbc.JdbcFlowPersistence}-backed
 *       checkpoint produced at the approval pause can serialize cleanly.
 *       The reasoning phase is already complete at this point so the
 *       conversation history and the per-run trajectory are no longer
 *       needed on the resumed run.</li>
 * </ol>
 */
public final class HandoffToApprovalNode extends Node<Void, LeaveCase> {

    public HandoffToApprovalNode() {
        super(1, 0);
        setName("HandoffToApproval");
    }

    @Override public Void prep(FlowContext<?> shared) { return null; }

    @Override
    public LeaveCase exec(Void prepRes) {
        FlowContext<?> shared = currentShared();
        if (shared == null) return null;
        return (LeaveCase) shared.getAttribute(CreateHrCaseDraftTool.DRAFT_CASE);
    }

    @Override
    public String post(FlowContext<?> shared, Void prepRes, LeaveCase draft) {
        if (draft == null) return "no_draft";

        // Drop non-serializable transient state before the flow
        // potentially pauses at the approval gate for persistence. The
        // AgentContext carries Spring AI messages; AgentHarness.LAST_RESULT
        // carries the non-Serializable AgentResult trajectory.
        if (shared != null) {
            if (AgentContextAccess.isPresent(shared)) {
                shared.removeAttribute(
                        com.easyflow.agent.AgentContextAccess.KEY.name());
            }
            shared.remove(AgentHarness.LAST_RESULT);
        }
        return "default";
    }
}
