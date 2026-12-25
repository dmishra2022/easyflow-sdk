package com.easyflow.harness.internal;

import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.harness.StopReason;

/**
 * Typed slots on the shared {@link FlowContext} used by the harness's
 * internal nodes / hooks to cooperate.
 *
 * <p>Kept package-private at the namespace level so external callers
 * don't accidentally depend on it; external observability goes through
 * {@link com.easyflow.harness.AgentResult}.</p>
 */
public final class HarnessSignals {

    /** Set when a stop condition has matched; checked by {@link StopGateNode}. */
    public static final FlowContextKey<Boolean> STOP_REQUESTED =
            FlowContextKey.of("easyflow.harness.stopRequested");

    /** Terminal {@link StopReason} written by the harness's terminal nodes. */
    public static final FlowContextKey<StopReason> TERMINAL_REASON =
            FlowContextKey.of("easyflow.harness.terminalReason");

    /** Current delegation depth for sub-agent invocations. */
    public static final FlowContextKey<Integer> DELEGATION_DEPTH =
            FlowContextKey.of("easyflow.harness.delegationDepth");

    private HarnessSignals() {}

    public static void requestStop(FlowContext<?> shared) {
        if (shared == null) return;
        shared.put(STOP_REQUESTED, Boolean.TRUE);
    }

    public static boolean isStopRequested(FlowContext<?> shared) {
        return shared != null && Boolean.TRUE.equals(shared.get(STOP_REQUESTED));
    }

    public static void setTerminalReason(FlowContext<?> shared, StopReason reason) {
        if (shared == null) return;
        shared.put(TERMINAL_REASON, reason);
    }

    public static StopReason terminalReason(FlowContext<?> shared) {
        return shared != null ? shared.get(TERMINAL_REASON) : null;
    }

    public static int incrementDelegationDepth(FlowContext<?> shared) {
        if (shared == null) return 1;
        int prior = shared.get(DELEGATION_DEPTH, 0);
        int updated = prior + 1;
        shared.put(DELEGATION_DEPTH, updated);
        return updated;
    }

    public static void decrementDelegationDepth(FlowContext<?> shared) {
        if (shared == null) return;
        int prior = shared.get(DELEGATION_DEPTH, 0);
        if (prior > 0) shared.put(DELEGATION_DEPTH, prior - 1);
    }

    public static int currentDelegationDepth(FlowContext<?> shared) {
        return shared != null ? shared.get(DELEGATION_DEPTH, 0) : 0;
    }
}
