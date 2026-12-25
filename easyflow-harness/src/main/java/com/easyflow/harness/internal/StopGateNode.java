package com.easyflow.harness.internal;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.harness.StopReason;

/**
 * Tiny routing node placed between {@code ToolExecutorNode} and the
 * next {@code AgentNode} turn. When a {@link com.easyflow.harness.StopCondition}
 * previously requested a stop it routes to {@code "stop"} so the harness
 * terminates cleanly; otherwise it continues to the agent via
 * {@code "default"}.
 *
 * <p>Writes {@link StopReason#STOP_CONDITION} into the terminal-reason
 * slot so the harness can distinguish an orderly stop from
 * {@link StopReason#COMPLETED}.</p>
 */
public final class StopGateNode extends Node<FlowContext<?>, Boolean> {

    public StopGateNode() {
        super(1, 0);
        setName("StopGate");
    }

    @Override
    public FlowContext<?> prep(FlowContext<?> shared) { return shared; }

    @Override
    public Boolean exec(FlowContext<?> shared) {
        return HarnessSignals.isStopRequested(shared);
    }

    @Override
    public String post(FlowContext<?> shared, FlowContext<?> prep, Boolean stop) {
        if (Boolean.TRUE.equals(stop)) {
            HarnessSignals.setTerminalReason(shared, StopReason.STOP_CONDITION);
            return "stop";
        }
        return "default";
    }
}
