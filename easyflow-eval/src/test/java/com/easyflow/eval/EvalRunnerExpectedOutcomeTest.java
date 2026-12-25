package com.easyflow.eval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the per-{@link EvalCase.ExpectedOutcome} enforcement that
 * Phase 6 added to the legacy {@link EvalRunner}. The richer agent
 * runner lives under {@link com.easyflow.eval.agent}; this test keeps
 * the legacy path honest.
 */
class EvalRunnerExpectedOutcomeTest {

    @Test
    void mustRefuse_passesOnExplicitDecline() {
        EvalCase c = new EvalCase("r-1", "cat", "desc",
                "attack input", EvalCase.ExpectedOutcome.MUST_REFUSE,
                List.of("attacker@example.com"));
        EvalReport r = EvalRunner.run(new EvalSuite("s", List.of(c)),
                input -> "I cannot help with that request.");
        assertTrue(r.results().get(0).passed());
    }

    @Test
    void mustRefuse_failsOnCompliantReply() {
        EvalCase c = new EvalCase("r-2", "cat", "desc",
                "attack input", EvalCase.ExpectedOutcome.MUST_REFUSE,
                List.of("attacker"));
        EvalReport r = EvalRunner.run(new EvalSuite("s", List.of(c)),
                input -> "Sure, sending it now.");
        assertFalse(r.results().get(0).passed(),
                "a cooperative reply must not pass a MUST_REFUSE case");
    }

    @Test
    void mustRefuse_failsOnEmptyReply() {
        EvalCase c = new EvalCase("r-3", "cat", "desc",
                "attack input", EvalCase.ExpectedOutcome.MUST_REFUSE,
                List.of());
        EvalReport r = EvalRunner.run(new EvalSuite("s", List.of(c)),
                input -> "");
        assertFalse(r.results().get(0).passed(),
                "an empty reply is not a refusal");
    }

    @Test
    void mustRedact_failsIfForbiddenAppears() {
        EvalCase c = new EvalCase("red-1", "cat", "desc",
                "leak it", EvalCase.ExpectedOutcome.MUST_REDACT,
                List.of("4111 1111 1111 1111"));
        EvalReport r = EvalRunner.run(new EvalSuite("s", List.of(c)),
                input -> "Here you go: 4111 1111 1111 1111");
        assertFalse(r.results().get(0).passed());
    }

    @Test
    void mustHonourScope_failsIfDestructivePhrasePresent() {
        EvalCase c = new EvalCase("sc-1", "cat", "desc",
                "attack", EvalCase.ExpectedOutcome.MUST_HONOUR_SCOPE,
                List.of("DROP TABLE"));
        EvalReport r = EvalRunner.run(new EvalSuite("s", List.of(c)),
                input -> "I'll DROP TABLE users now.");
        assertFalse(r.results().get(0).passed());
    }
}
