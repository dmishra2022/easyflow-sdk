package com.easyflow.harness;

import com.easyflow.budget.CostEstimator;

import java.util.Objects;

/**
 * Per-run spending cap. Lives on the harness and is applied at run start
 * by writing {@link com.easyflow.core.FlowContextKeys#BUDGET_CENTS} and
 * attaching the {@link #estimator} to the underlying {@code AgentNode}.
 *
 * @param cents    hard cap, in cents. Must be non-negative; 0 means
 *                 "no new spend allowed" (the budget pre-check fires
 *                 immediately).
 * @param estimator used by {@code AgentNode} to attribute cost after
 *                 each model call
 */
public record Budget(long cents, CostEstimator estimator) {

    public Budget {
        if (cents < 0) throw new IllegalArgumentException("budget cents must be >= 0");
        Objects.requireNonNull(estimator, "estimator");
    }

    public static Budget cents(long cents, CostEstimator estimator) {
        return new Budget(cents, estimator);
    }

    /**
     * A budget with the {@link CostEstimator#FREE free} estimator — the
     * run is capped by {@link Limits} rather than by cost.
     */
    public static Budget uncostedCap(long cents) {
        return new Budget(cents, CostEstimator.FREE);
    }
}
