package com.easyflow.eval.agent;

import com.easyflow.harness.AgentResult;

/**
 * SPI for semantic / qualitative scoring of an {@link AgentResult}
 * beyond what {@link Expectations} can express with regex / substring /
 * stop-reason checks. A {@code Judge} is optional — scenarios can pass
 * on hard-coded expectations alone.
 *
 * <p>Two shipped implementations:</p>
 * <ul>
 *   <li>{@link ScriptedJudge} — returns a canned verdict; useful in
 *       deterministic tests of the eval harness itself.</li>
 *   <li>{@link LlmJudge} — asks an LLM to grade the reply against a
 *       rubric; swap for a live {@code ChatClient} in integration tests
 *       and for a {@code ScriptedChatClient} in unit tests.</li>
 * </ul>
 */
@FunctionalInterface
public interface Judge {

    /**
     * Pass / fail verdict for one scenario trial.
     *
     * @param passed  {@code true} if the reply meets the rubric
     * @param score   numeric score (0.0..1.0) — purely informational
     * @param reason  one-line explanation attached to the trial record
     */
    record Verdict(boolean passed, double score, String reason) {}

    /** Produce a verdict for one scenario trial. */
    Verdict judge(AgentScenario scenario, AgentResult result);

    /** A judge that always returns {@code passed=true}. Used as the default. */
    Judge ALWAYS_PASS = (s, r) -> new Verdict(true, 1.0, "no judge configured");
}
