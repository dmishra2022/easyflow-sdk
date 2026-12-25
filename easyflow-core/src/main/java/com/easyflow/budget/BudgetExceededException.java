package com.easyflow.budget;

import com.easyflow.exception.EasyFlowException;

/**
 * Thrown when an operation would push the cumulative cost tracked on
 * {@code FlowContextKeys.COST_SPENT_CENTS} past the per-flow limit set in
 * {@code FlowContextKeys.BUDGET_CENTS}.
 */
public class BudgetExceededException extends EasyFlowException {
    private static final long serialVersionUID = 1L;

    private final long budgetCents;
    private final long spentCents;

    public BudgetExceededException(long budgetCents, long spentCents) {
        super("Budget of " + budgetCents + " cents exceeded (spent "
                + spentCents + " cents)");
        this.budgetCents = budgetCents;
        this.spentCents = spentCents;
    }

    public long getBudgetCents() { return budgetCents; }
    public long getSpentCents()  { return spentCents; }
}
