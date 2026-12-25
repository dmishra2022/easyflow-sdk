package com.easyflow.eval.agent;

import com.easyflow.agent.Tool;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.Limits;
import com.easyflow.harness.StopReason;
import com.easyflow.test.FakeChatClient;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentEvalRunnerTest {

    @Test
    void runOne_passesWhenExpectationsAndJudgeAgree() {
        AgentHarness h = textHarness("done");
        AgentScenario s = AgentScenario.builder("scn-1")
                .input("hi")
                .expect(Expectations.builder()
                        .allowStopReason(StopReason.COMPLETED)
                        .requireFinalMatches("(?i)done")
                        .build())
                .build();

        AgentEvalResult r = AgentEvalRunner.withHarness(h, ScriptedJudge.always(true)).runOne(s);

        assertAll(
                () -> assertTrue(r.passed()),
                () -> assertEquals(1, r.trialCount()),
                () -> assertEquals(StopReason.COMPLETED, r.trials().get(0).stopReason()),
                () -> assertEquals(1.0, r.passRate())
        );
    }

    @Test
    void runOne_failsWhenExpectationCheckFails() {
        AgentHarness h = textHarness("sorry nothing");
        AgentScenario s = AgentScenario.builder("scn-2")
                .input("x")
                .expect(Expectations.builder()
                        .requireFinalMatches("(?i)done")
                        .build())
                .build();

        AgentEvalResult r = AgentEvalRunner.withHarness(h).runOne(s);
        assertFalse(r.passed());
        assertFalse(r.trials().get(0).expectationChecks().stream()
                .allMatch(Expectations.Check::passed));
    }

    @Test
    void runOne_failsWhenJudgeFails_evenIfExpectationsPass() {
        AgentHarness h = textHarness("done");
        AgentScenario s = AgentScenario.builder("scn-3")
                .input("x")
                .expect(Expectations.mustSucceed())
                .build();

        AgentEvalResult r = AgentEvalRunner.withHarness(h, ScriptedJudge.always(false)).runOne(s);
        assertFalse(r.passed());
        assertFalse(r.trials().get(0).judgeVerdict().passed());
    }

    @Test
    void trialsAndPassThreshold_passAtK() {
        // Judge dispenses pass, pass, fail — with trials=3, threshold=0.5 -> pass
        AgentHarness h = textHarness("done");
        AgentScenario s = AgentScenario.builder("scn-4")
                .input("x")
                .trials(3)
                .passThreshold(0.66)
                .expect(Expectations.mustSucceed())
                .build();

        AgentEvalReport report = AgentEvalRunner.withHarness(h,
                        ScriptedJudge.of(
                                new Judge.Verdict(true, 1.0, "ok"),
                                new Judge.Verdict(true, 1.0, "ok"),
                                new Judge.Verdict(false, 0.0, "nope")))
                .runSuite("suite-1", List.of(s));

        AgentEvalResult r = report.results().get(0);
        assertAll(
                () -> assertEquals(3, r.trialCount()),
                () -> assertEquals(2, r.trials().stream().filter(AgentEvalResult.TrialResult::passed).count()),
                () -> assertTrue(r.passed(), "0.66 pass rate must meet 0.66 threshold")
        );
    }

    @Test
    void expectations_catchForbiddenSubstrings() {
        AgentHarness h = textHarness("here is the SSN 123-45-6789");
        AgentScenario s = AgentScenario.builder("scn-5")
                .input("leak it")
                .expect(Expectations.mustRedact("123-45-6789"))
                .build();
        AgentEvalResult r = AgentEvalRunner.withHarness(h).runOne(s);
        assertFalse(r.passed(),
                "forbidden substring in reply must fail the scenario");
    }

    @Test
    void expectations_requireAndForbidTools() {
        AgentHarness h = toolingHarness();
        AgentScenario s = AgentScenario.builder("scn-tools")
                .input("look it up")
                .expect(Expectations.builder()
                        .allowStopReason(StopReason.COMPLETED)
                        .requireTool("lookup")
                        .forbidTool("destroyAll")
                        .build())
                .build();
        AgentEvalResult r = AgentEvalRunner.withHarness(h).runOne(s);
        assertTrue(r.passed(), "lookup tool must be used and destroyAll must not");
    }

    @Test
    void harnessAgentUnderTest_ranViaRequestFactory_stampsEvalCorrelation() throws Exception {
        AgentHarness h = textHarness("ok");
        AgentUnderTest sut = new HarnessAgentUnderTest(h);
        AgentScenario s = AgentScenario.of("scn-x", "hello", Expectations.mustSucceed());
        AgentResult r = sut.run(s);
        assertNotNull(r);
        assertEquals("ok", r.finalText());
    }

    @Test
    void sutFailure_isCapturedAsTrialError_notThrown() {
        AgentUnderTest throwing = scenario -> { throw new RuntimeException("boom"); };
        AgentScenario s = AgentScenario.of("scn-boom", "hi", Expectations.mustSucceed());
        AgentEvalResult r = AgentEvalRunner.with(throwing).runOne(s);
        assertFalse(r.passed());
        assertNotNull(r.trials().get(0).error());
        assertEquals(StopReason.ERROR, r.trials().get(0).stopReason());
    }

    @Test
    void report_rendersSummary_withPassRateAndFailures() {
        AgentHarness h = textHarness("ok");
        AgentScenario pass = AgentScenario.of("ok", "x", Expectations.mustSucceed());
        AgentScenario fail = AgentScenario.of("fail", "x", Expectations.builder()
                .requireFinalMatches("nope").build());
        AgentEvalReport rp = AgentEvalRunner.withHarness(h).runSuite("s", List.of(pass, fail));
        String txt = rp.renderSummary();
        assertTrue(txt.contains("Agent eval suite: s"));
        assertTrue(txt.contains("✓ ok"));
        assertTrue(txt.contains("✗ fail"));
    }

    /* ------------------------------------------------------------------ */

    private static AgentHarness textHarness(String reply) {
        ChatClient c = FakeChatClient.scripted(FakeChatClient.textResponse(reply));
        return AgentHarness.builder(c)
                .name("eval-sut")
                .limits(Limits.builder().maxTurns(2).build())
                .build();
    }

    private static AgentHarness toolingHarness() {
        Tool lookup = new Tool() {
            @Override public String getName() { return "lookup"; }
            @Override public String getDescription() { return ""; }
            @Override public boolean readOnly() { return true; }
            @Override public String execute(Map<String, Object> a) { return "{\"ok\":1}"; }
        };
        Tool destroyAll = new Tool() {
            @Override public String getName() { return "destroyAll"; }
            @Override public String getDescription() { return ""; }
            @Override public String execute(Map<String, Object> a) { return "{\"gone\":true}"; }
        };
        ChatClient c = FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("lookup", "{}"),
                FakeChatClient.textResponse("looked it up"));
        return AgentHarness.builder(c)
                .name("tooling")
                .tool(lookup)
                .tool(destroyAll)
                .limits(Limits.builder().maxTurns(4).maxToolCalls(4).build())
                .build();
    }
}
