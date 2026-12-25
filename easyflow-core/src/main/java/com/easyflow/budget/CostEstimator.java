package com.easyflow.budget;

/**
 * Converts raw token counts into a cost expressed in whole cents.
 *
 * <p>Deliberately simple: callers supply a {@code centsPerThousandTokens}
 * figure for prompt and completion tokens, drawn from their provider's
 * pricing sheet. More sophisticated schemes (per-model pricing, cached
 * tokens, image modality, etc.) can be modelled by implementing this
 * interface directly.</p>
 */
@FunctionalInterface
public interface CostEstimator {

    /** Zero-cost estimator; useful in tests and for free-tier models. */
    CostEstimator FREE = (prompt, completion) -> 0L;

    long estimateCents(long promptTokens, long completionTokens);

    /** Flat per-thousand-token estimator. */
    static CostEstimator flat(double promptCentsPerKToken, double completionCentsPerKToken) {
        return (prompt, completion) -> {
            double cost = (prompt / 1000.0) * promptCentsPerKToken
                    + (completion / 1000.0) * completionCentsPerKToken;
            return (long) Math.ceil(cost);
        };
    }
}
