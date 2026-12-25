package com.easyflow.exception;

/**
 * Thrown by {@code ToolExecutorNode} when a single flow run has made
 * more tool calls than the configured {@code setMaxToolCalls(int)} cap,
 * or when consecutive tool errors exceed
 * {@code setMaxConsecutiveToolErrors(int)}.
 *
 * <p>Both limits protect against a cycle where a flawed agent keeps
 * requesting the same failing tool. The counter is kept on the shared
 * {@link com.easyflow.core.FlowContext} so it survives across
 * reason / act iterations.</p>
 */
public class ToolCallLimitException extends EasyFlowException {

    private static final long serialVersionUID = 1L;

    /** Which specific limit tripped — tool-call count or consecutive errors. */
    public enum Kind { TOTAL_CALLS, CONSECUTIVE_ERRORS }

    private final Kind kind;
    private final int limit;
    private final int observed;

    public ToolCallLimitException(Kind kind, int limit, int observed) {
        super(kind == Kind.TOTAL_CALLS
                ? "Tool call limit exceeded: observed " + observed
                        + " calls, limit is " + limit
                : "Consecutive tool-error limit exceeded: observed "
                        + observed + " errors in a row, limit is " + limit);
        this.kind = kind;
        this.limit = limit;
        this.observed = observed;
    }

    public Kind getKind() {
        return kind;
    }

    public int getLimit() {
        return limit;
    }

    public int getObserved() {
        return observed;
    }
}
