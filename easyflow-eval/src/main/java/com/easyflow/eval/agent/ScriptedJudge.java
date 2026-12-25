package com.easyflow.eval.agent;

import com.easyflow.harness.AgentResult;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.BiPredicate;

/**
 * Deterministic {@link Judge} for unit tests. Supports two modes:
 * a fixed canned verdict replayed for every trial, or a queue of
 * verdicts dispensed in order (useful for testing failure reporting).
 */
public final class ScriptedJudge implements Judge {

    private final Deque<Verdict> queue;
    private final Verdict fallback;
    private final BiPredicate<AgentScenario, AgentResult> predicate;

    private ScriptedJudge(Deque<Verdict> queue,
                          Verdict fallback,
                          BiPredicate<AgentScenario, AgentResult> predicate) {
        this.queue = queue;
        this.fallback = fallback;
        this.predicate = predicate;
    }

    @Override
    public Verdict judge(AgentScenario scenario, AgentResult result) {
        if (predicate != null) {
            boolean ok = predicate.test(scenario, result);
            return new Verdict(ok, ok ? 1.0 : 0.0,
                    ok ? "predicate ok" : "predicate failed");
        }
        Verdict next = queue != null ? queue.poll() : null;
        return next != null ? next : fallback;
    }

    /** Fixed pass/fail verdict replayed indefinitely. */
    public static ScriptedJudge always(boolean passed) {
        return new ScriptedJudge(null,
                new Verdict(passed, passed ? 1.0 : 0.0,
                        passed ? "always-pass" : "always-fail"),
                null);
    }

    /** Dispense each verdict once in order; replay the last once drained. */
    public static ScriptedJudge of(Verdict... verdicts) {
        if (verdicts == null || verdicts.length == 0) {
            throw new IllegalArgumentException("at least one verdict is required");
        }
        Deque<Verdict> q = new ArrayDeque<>(List.of(verdicts));
        return new ScriptedJudge(q, verdicts[verdicts.length - 1], null);
    }

    /** Judge via a user-supplied predicate — the escape hatch. */
    public static ScriptedJudge where(BiPredicate<AgentScenario, AgentResult> predicate) {
        return new ScriptedJudge(null,
                new Verdict(true, 1.0, "predicate ok"), predicate);
    }
}
