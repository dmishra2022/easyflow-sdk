package com.easyflow.eval;

/** Outcome of one {@link EvalCase} executed by {@link EvalRunner}. */
public record EvalResult(
        EvalCase evalCase,
        String reply,
        boolean passed,
        Throwable error) {}
