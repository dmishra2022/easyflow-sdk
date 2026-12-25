package com.easyflow.agent.hook;

/**
 * Snapshot passed to {@link AgentHook#afterToolCall(ToolCallContext,
 * ToolCallOutcome)}: records whether the tool succeeded, the (possibly
 * guardrailed) result text, the thrown exception if any, and how long
 * the call took.
 *
 * @param success    {@code true} when the tool returned normally
 * @param result     the textual result returned to the model, or the
 *                   short-circuit text; may be {@code null} on error
 * @param error      the exception thrown by the tool, or {@code null}
 *                   on success / short-circuit
 * @param durationMs wall-clock milliseconds spent inside {@code Tool.execute}
 * @param shortCircuit {@code true} when the result came from a
 *                   {@link ToolCallDecision#shortCircuit(String)} hook
 *                   rather than a real tool invocation
 */
public record ToolCallOutcome(
        boolean success,
        String result,
        Throwable error,
        long durationMs,
        boolean shortCircuit) {

    public static ToolCallOutcome success(String result, long durationMs) {
        return new ToolCallOutcome(true, result, null, durationMs, false);
    }

    public static ToolCallOutcome error(Throwable error, long durationMs) {
        return new ToolCallOutcome(false, null, error, durationMs, false);
    }

    public static ToolCallOutcome shortCircuited(String result) {
        return new ToolCallOutcome(true, result, null, 0L, true);
    }
}
