package com.easyflow.harness;

/**
 * Classification of why an agent run ended.
 *
 * <p>Populated into every {@link AgentResult} so callers (eval
 * harnesses, UIs, orchestrators) can branch on run outcome without
 * parsing the final text.</p>
 */
public enum StopReason {

    /** Reasoning finished normally (no more tool calls to make). */
    COMPLETED,

    /** A {@link StopCondition} configured on the harness matched. */
    STOP_CONDITION,

    /**
     * The agent hit the configured {@link Limits#maxTurns()} before
     * finishing. The run carries a trajectory up to that point.
     */
    MAX_TURNS,

    /** The tool-call cap in {@link Limits#maxToolCalls()} was reached. */
    MAX_TOOL_CALLS,

    /** The consecutive-tool-error cap was reached. */
    TOOL_ERRORS,

    /** A {@link Budget} ran out. */
    BUDGET,

    /** A guardrail blocked the run (PROMPT / RESPONSE / TOOL_ARGS / TOOL_RESULT). */
    GUARDRAIL_BLOCK,

    /** The autonomy policy blocked a tool the model wanted to call. */
    AUTONOMY_BLOCK,

    /**
     * A destructive tool required approval and no grant was present.
     * Paired with {@link ApprovalHandler#pauseForHuman()} to produce a
     * paused run that can be resumed after approval.
     */
    NEEDS_APPROVAL,

    /** The wall-clock timeout expired. */
    TIMEOUT,

    /** A caller cancelled the run (via the runtime, phase 4). */
    CANCELLED,

    /** Any unclassified failure. The {@link AgentResult#error()} is populated. */
    ERROR
}
