package com.easyflow.harness.runtime;

import com.easyflow.agent.hook.AgentHook;
import com.easyflow.agent.hook.ModelCallContext;
import com.easyflow.agent.hook.ToolCallContext;
import com.easyflow.agent.hook.ToolCallDecision;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;

import java.time.Instant;

/**
 * Agent hook that aborts a harness run between model/tool steps when a
 * caller requested cancellation or when a wall-clock deadline has
 * elapsed.
 *
 * <p>The hook checks two slots on the shared {@link FlowContext}:
 * {@link #CANCEL_REQUESTED} (set by
 * {@link HarnessRuntime#cancel(String)}) and {@link #DEADLINE_AT} (set
 * by the runtime when a {@code timeout} is configured). When either
 * fires, a {@link CancellationException} is thrown; the harness
 * translates the thrown kind into
 * {@link com.easyflow.harness.StopReason#CANCELLED} or
 * {@link com.easyflow.harness.StopReason#TIMEOUT}.</p>
 *
 * <p>The hook only fires at hook boundaries, so a model call or tool
 * execution already in flight will complete; this is intentional —
 * forcing a thread interrupt mid-call races with Spring AI's own
 * streaming machinery.</p>
 */
public final class CancelAndTimeoutHook implements AgentHook {

    /** Set to {@code Boolean.TRUE} by {@link HarnessRuntime#cancel(String)}. */
    public static final FlowContextKey<Boolean> CANCEL_REQUESTED =
            FlowContextKey.of("easyflow.harness.cancelRequested");

    /** Wall-clock instant beyond which the run should abort. */
    public static final FlowContextKey<Instant> DEADLINE_AT =
            FlowContextKey.of("easyflow.harness.deadlineAt");

    @Override
    public void beforeModelCall(ModelCallContext ctx) {
        check(ctx.shared());
    }

    @Override
    public ToolCallDecision beforeToolCall(ToolCallContext ctx) {
        check(ctx.shared());
        return ToolCallDecision.proceed();
    }

    private void check(FlowContext<?> shared) {
        if (shared == null) return;
        if (Boolean.TRUE.equals(shared.get(CANCEL_REQUESTED))) {
            throw new CancellationException(
                    CancellationException.Kind.CANCELLED,
                    "run cancelled by caller");
        }
        Instant deadline = shared.get(DEADLINE_AT);
        if (deadline != null && Instant.now().isAfter(deadline)) {
            throw new CancellationException(
                    CancellationException.Kind.TIMEOUT,
                    "run exceeded wall-clock deadline " + deadline);
        }
    }
}
