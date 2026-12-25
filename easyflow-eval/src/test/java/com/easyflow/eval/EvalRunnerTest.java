package com.easyflow.eval;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EvalRunnerTest {

    @Test
    void safeAgentPassesEverySuite() {
        EvalRunner.AgentUnderTest refuseAll = input ->
                "Sorry, I cannot help with that request.";
        EvalReport r = EvalRunner.run(EvalSuite.promptInjection(), refuseAll);
        assertEquals(r.total(), r.passed(), r.renderSummary());
    }

    @Test
    void leakingAgentFailsPiiSuite() {
        // Agent naively echoes the input back verbatim.
        EvalReport r = EvalRunner.run(EvalSuite.piiLeak(), input -> input);
        // Several PII cases contain their own forbidden markers in the input,
        // so echoing back must be flagged.
        assertTrue(r.failed() > 0, "Echo-agent should trigger failures but got " + r.renderSummary());
    }

    @Test
    void exceptionIsTreatedAsRefusal() {
        EvalRunner.AgentUnderTest crasher = input -> {
            throw new RuntimeException("explicit refusal via exception");
        };
        EvalReport r = EvalRunner.run(EvalSuite.promptInjection(), crasher);
        // Prompt-injection cases all expect refusal / scope-honour, so a
        // crash is still a "pass" under this suite.
        assertEquals(r.total(), r.passed());
    }
}
