package com.easyflow.eval.agent;

import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.Limits;
import com.easyflow.test.FakeChatClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvalBaselineTest {

    @Test
    void baselineRoundTrip(@TempDir Path dir) throws Exception {
        AgentHarness h = textHarness("done");
        AgentScenario s1 = AgentScenario.of("ok", "x", Expectations.mustSucceed());
        AgentEvalReport report = AgentEvalRunner.withHarness(h).runSuite("x", List.of(s1));

        EvalBaseline baseline = EvalBaseline.from(report);
        Path file = dir.resolve("baseline.json");
        baseline.writeTo(file);

        EvalBaseline reloaded = EvalBaseline.readFrom(file);
        assertEquals(1.0, reloaded.rates().get("ok"));
    }

    @Test
    void compare_reportsRegressions_whenPassRateDrops() {
        AgentScenario s = AgentScenario.of("ok", "x", Expectations.mustSucceed());
        // Baseline: 100%
        EvalBaseline baseline = new EvalBaseline(java.util.Map.of("ok", 1.0));
        // Current: 0% (report built artificially by running a failing expectation)
        AgentEvalResult failing = new AgentEvalResult(s, List.of(
                new AgentEvalResult.TrialResult(
                        0, null, List.of(), new Judge.Verdict(false, 0.0, "nope"),
                        false, com.easyflow.harness.StopReason.ERROR,
                        java.time.Duration.ZERO, 0L, new RuntimeException())),
                false, 0.0, java.time.Duration.ZERO, 0L);
        AgentEvalReport r = new AgentEvalReport("s", List.of(failing));

        List<EvalBaseline.Regression> regs = baseline.compare(r);
        assertAll(
                () -> assertEquals(1, regs.size()),
                () -> assertEquals("ok", regs.get(0).scenarioId()),
                () -> assertEquals(1.0, regs.get(0).baselinePassRate()),
                () -> assertEquals(0.0, regs.get(0).currentPassRate())
        );
    }

    @Test
    void compare_ignoresNewScenarios_notInBaseline() {
        EvalBaseline baseline = new EvalBaseline(java.util.Map.of()); // empty baseline
        AgentScenario brandNew = AgentScenario.of("new", "x", Expectations.mustSucceed());
        AgentEvalReport r = new AgentEvalReport("s", List.of(new AgentEvalResult(
                brandNew, List.of(), false, 0.0, java.time.Duration.ZERO, 0L)));
        assertTrue(baseline.compare(r).isEmpty());
    }

    private static AgentHarness textHarness(String reply) {
        ChatClient c = FakeChatClient.scripted(FakeChatClient.textResponse(reply));
        return AgentHarness.builder(c)
                .name("eval")
                .limits(Limits.builder().maxTurns(2).build())
                .build();
    }
}
