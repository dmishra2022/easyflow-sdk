package com.easyflow.harness.internal;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.harness.StopReason;

/**
 * Terminal node that just records a {@link StopReason} on the shared
 * context and returns {@code "default"}. Used to close the harness
 * graph's {@code max_turns} / stop-condition branches with an explicit
 * reason the surrounding runner can read.
 */
public final class TerminalNode extends Node<FlowContext<?>, Void> {

    private final StopReason reason;

    public TerminalNode(StopReason reason, String nodeName) {
        super(1, 0);
        this.reason = reason;
        setName(nodeName);
    }

    @Override
    public FlowContext<?> prep(FlowContext<?> shared) { return shared; }

    @Override
    public Void exec(FlowContext<?> shared) {
        HarnessSignals.setTerminalReason(shared, reason);
        return null;
    }

    @Override
    public String post(FlowContext<?> shared, FlowContext<?> prep, Void execRes) {
        return "default";
    }
}
