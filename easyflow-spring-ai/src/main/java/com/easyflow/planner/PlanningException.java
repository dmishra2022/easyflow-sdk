package com.easyflow.planner;

/**
 * Raised by {@link Planner#planDefinition} and {@link Planner#refineDefinition}
 * in {@linkplain PlannerOptions#strict() strict mode} when no model is
 * available, the model call fails, or its answer contains no steps.
 */
public class PlanningException extends RuntimeException {

    public PlanningException(String message) {
        super(message);
    }

    public PlanningException(String message, Throwable cause) {
        super(message, cause);
    }
}
