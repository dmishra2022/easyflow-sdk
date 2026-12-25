package com.easyflow.examples.leave.api;

import com.easyflow.eval.agent.AgentScenario;
import com.easyflow.eval.agent.Judge;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.StopReason;
import com.easyflow.harness.Trajectory;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftCaseJudgeTest {

    private final AgentScenario scenario = AgentScenario.builder("uk").input("Employee emp-uk-001 says: due soon").build();

    @Test
    void theJudgeSeesTheDraftWhenTheHarnessStopsOnIt() {
        Trajectory trajectory = new Trajectory();
        trajectory.addTurn(0, 3).addToolCall(new Trajectory.ToolCallRecord("c1", "create_hr_case",
                Map.of("country", "UK", "policy_citation", "UK-PL-001"), "{}", true, false, null, null, 3));
        String seen = judged(new AgentResult(null, StopReason.STOP_CONDITION, trajectory, null, null, "f", null, null));
        assertTrue(seen.contains("Closing reply: (none)"), seen);
        assertTrue(seen.contains("policy_citation=UK-PL-001"), seen);
    }

    @Test
    void aMissingDraftIsSpelledOut() {
        String seen = judged(new AgentResult("All done", StopReason.COMPLETED, new Trajectory(), null, null, "f", null, null));
        assertTrue(seen.contains("Closing reply: All done"), seen);
        assertTrue(seen.contains("create_hr_case was not called successfully"), seen);
    }

    private String judged(AgentResult result) {
        AtomicReference<String> text = new AtomicReference<>();
        Judge capture = (s, r) -> {
            text.set(r.finalText());
            return new Judge.Verdict(true, 1.0, "");
        };
        new DraftCaseJudge(capture).judge(scenario, result);
        return text.get();
    }
}
