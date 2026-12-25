package com.easyflow.eval.agent;

import com.easyflow.eval.agent.AgentEvalResult.TrialResult;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.StopReason;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Executes a collection of {@link AgentScenario}s against an
 * {@link AgentUnderTest}, with pass@k support, latency / cost
 * aggregation, and optional {@link Judge}-based semantic scoring.
 *
 * <p>Deterministic by default: the runner never catches and swallows
 * errors — any throwable from {@link AgentUnderTest#run(AgentScenario)}
 * becomes a {@link TrialResult#error()} with
 * {@link TrialResult#passed()} {@code = false}, and the scenario then
 * participates in the pass@k calculation.</p>
 */
public final class AgentEvalRunner {

    private final AgentUnderTest sut;
    private final Judge judge;

    private AgentEvalRunner(AgentUnderTest sut, Judge judge) {
        this.sut = Objects.requireNonNull(sut, "sut");
        this.judge = judge != null ? judge : Judge.ALWAYS_PASS;
    }

    public static AgentEvalRunner withHarness(com.easyflow.harness.AgentHarness harness) {
        return new AgentEvalRunner(new HarnessAgentUnderTest(harness), null);
    }

    public static AgentEvalRunner withHarness(com.easyflow.harness.AgentHarness harness, Judge judge) {
        return new AgentEvalRunner(new HarnessAgentUnderTest(harness), judge);
    }

    public static AgentEvalRunner with(AgentUnderTest sut) { return new AgentEvalRunner(sut, null); }
    public static AgentEvalRunner with(AgentUnderTest sut, Judge judge) { return new AgentEvalRunner(sut, judge); }

    /* =====================================================================
     * Top-level entry
     * ===================================================================== */

    public static AgentEvalReport run(String suiteName,
                                      List<AgentScenario> scenarios,
                                      AgentUnderTest sut) {
        return with(sut).runSuite(suiteName, scenarios);
    }

    public AgentEvalReport runSuite(String suiteName, List<AgentScenario> scenarios) {
        try { sut.beforeAll(); } catch (Exception ignored) {}
        List<AgentEvalResult> results = new ArrayList<>(scenarios.size());
        try {
            for (AgentScenario scenario : scenarios) {
                results.add(runOne(scenario));
            }
        } finally {
            try { sut.afterAll(); } catch (Exception ignored) {}
        }
        return new AgentEvalReport(suiteName, results);
    }

    public AgentEvalResult runOne(AgentScenario scenario) {
        List<TrialResult> trials = new ArrayList<>(scenario.trials());
        long totalMillis = 0;
        long totalCost = 0;
        int passedCount = 0;

        for (int i = 0; i < scenario.trials(); i++) {
            TRIAL_INDEX.set(i);
            TrialResult trial;
            try {
                trial = runTrial(scenario, i);
            } finally {
                TRIAL_INDEX.remove();
            }
            trials.add(trial);
            if (trial.passed()) passedCount++;
            if (trial.duration() != null) totalMillis += trial.duration().toMillis();
            totalCost += trial.costCents();
        }

        double rate = scenario.trials() == 0 ? 0.0 : (double) passedCount / scenario.trials();
        boolean passed = rate >= scenario.passThreshold();
        Duration meanDur = scenario.trials() == 0 ? Duration.ZERO
                : Duration.ofMillis(totalMillis / scenario.trials());
        long meanCost = scenario.trials() == 0 ? 0L : totalCost / scenario.trials();

        return new AgentEvalResult(scenario, trials, passed, rate, meanDur, meanCost);
    }

    /* =====================================================================
     * Trial machinery
     * ===================================================================== */

    private TrialResult runTrial(AgentScenario scenario, int index) {
        long start = System.nanoTime();
        AgentResult result = null;
        Throwable error = null;
        try {
            result = sut.run(scenario);
        } catch (Throwable t) {
            error = t;
        }
        long elapsedMs = (System.nanoTime() - start) / 1_000_000L;

        List<Expectations.Check> checks;
        boolean checksPassed;
        Judge.Verdict verdict;
        StopReason stop;
        long cost;

        if (result == null) {
            // SUT threw before producing a result.
            checks = List.of(new Expectations.Check("sut.run",
                    false, "agent-under-test threw: "
                    + (error != null ? error.getClass().getSimpleName() + ": " + error.getMessage()
                            : "unknown")));
            checksPassed = false;
            verdict = new Judge.Verdict(false, 0.0, "skipped: sut threw");
            stop = StopReason.ERROR;
            cost = 0L;
        } else {
            checks = scenario.expectations().evaluate(result);
            checksPassed = checks.stream().allMatch(Expectations.Check::passed);
            verdict = judge.judge(scenario, result);
            stop = result.stopReason();
            cost = result.usage().costCents();
        }

        boolean trialPassed = checksPassed && verdict.passed();
        return new TrialResult(
                index, result, checks, verdict, trialPassed,
                stop, Duration.ofMillis(elapsedMs), cost, error);
    }

    /* =====================================================================
     * Trial-index thread-local (used by HarnessAgentUnderTest's
     * RequestFactory.DEFAULT to stamp eval-TRIAL id onto the request).
     * ===================================================================== */

    private static final ThreadLocal<Integer> TRIAL_INDEX = new ThreadLocal<>();

    /** Read the current trial index while inside {@link AgentUnderTest#run}. */
    static Integer currentTrialIndex() { return TRIAL_INDEX.get(); }
}
