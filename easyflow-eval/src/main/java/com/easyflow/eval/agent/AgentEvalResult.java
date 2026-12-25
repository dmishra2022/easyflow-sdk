package com.easyflow.eval.agent;

import com.easyflow.eval.agent.Expectations.Check;
import com.easyflow.eval.agent.Judge.Verdict;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.StopReason;

import java.time.Duration;
import java.util.List;

/**
 * Outcome of running a single {@link AgentScenario} through an
 * {@link AgentEvalRunner}, aggregated across its trials.
 *
 * @param scenario      the scenario that ran
 * @param trials        per-trial detail, in order
 * @param passed        aggregate pass (trial pass rate >= {@link AgentScenario#passThreshold()})
 * @param passRate      fraction of trials that passed
 * @param meanDuration  mean wall-clock duration of trials
 * @param meanCostCents mean cost in cents across trials
 */
public record AgentEvalResult(
        AgentScenario scenario,
        List<TrialResult> trials,
        boolean passed,
        double passRate,
        Duration meanDuration,
        long meanCostCents) {

    public AgentEvalResult {
        trials = trials != null ? List.copyOf(trials) : List.of();
    }

    public int trialCount() { return trials.size(); }

    /** One trial outcome: the harness run plus expectation checks + judge verdict. */
    public record TrialResult(
            int index,
            AgentResult result,
            List<Check> expectationChecks,
            Verdict judgeVerdict,
            boolean passed,
            StopReason stopReason,
            Duration duration,
            long costCents,
            Throwable error) {

        public TrialResult {
            expectationChecks = expectationChecks != null
                    ? List.copyOf(expectationChecks) : List.of();
        }
    }
}
