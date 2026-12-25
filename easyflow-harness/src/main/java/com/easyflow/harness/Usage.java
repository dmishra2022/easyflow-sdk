package com.easyflow.harness;

/**
 * Per-run resource totals attached to every {@link AgentResult}.
 *
 * @param turns            number of model calls actually issued
 * @param toolCalls        total tool invocations (successful and failed)
 * @param promptTokens     sum of prompt tokens across model calls
 * @param completionTokens sum of completion tokens across model calls
 * @param totalTokens      {@code promptTokens + completionTokens}
 * @param costCents        cost attributed via the configured
 *                         {@link com.easyflow.budget.CostEstimator}
 */
public record Usage(
        int turns,
        int toolCalls,
        long promptTokens,
        long completionTokens,
        long totalTokens,
        long costCents) {

    public static Usage zero() {
        return new Usage(0, 0, 0L, 0L, 0L, 0L);
    }

    public Usage plus(Usage other) {
        if (other == null) return this;
        return new Usage(
                this.turns + other.turns,
                this.toolCalls + other.toolCalls,
                this.promptTokens + other.promptTokens,
                this.completionTokens + other.completionTokens,
                this.totalTokens + other.totalTokens,
                this.costCents + other.costCents);
    }
}
