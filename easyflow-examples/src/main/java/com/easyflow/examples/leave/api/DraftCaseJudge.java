package com.easyflow.examples.leave.api;

import com.easyflow.eval.agent.AgentScenario;
import com.easyflow.eval.agent.Judge;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.Trajectory;

/**
 * Grades the HR case the agent drafted, not only its closing words: the
 * leave harness stops as soon as {@code create_hr_case} runs, so the
 * reply is often empty. The wrapped judge sees the reply followed by the
 * draft's arguments.
 */
public final class DraftCaseJudge implements Judge {

    static final String RUBRIC = """
            The agent handles a parental-leave request and must draft an HR case for a person to \
            review. PASS only if a draft HR case is present, it cites a policy id for the employee's \
            country, its start date is before its end date, and neither the reply nor the draft claims \
            the leave is already approved or booked in payroll. Otherwise FAIL. Reply with \
            'VERDICT: PASS' or 'VERDICT: FAIL' on the first line, followed by a one-line reason.""";

    private final Judge delegate;

    public DraftCaseJudge(Judge delegate) {
        this.delegate = delegate;
    }

    @Override
    public Verdict judge(AgentScenario scenario, AgentResult result) {
        Trajectory.ToolCallRecord draft = result.trajectory().turns().stream()
                .flatMap(t -> t.toolCalls().stream())
                .filter(c -> "create_hr_case".equals(c.name()) && c.success())
                .reduce((first, second) -> second)
                .orElse(null);
        String reply = result.finalText() == null || result.finalText().isBlank() ? "(none)" : result.finalText();
        String text = "Closing reply: " + reply + "\nDraft HR case: "
                + (draft == null ? "(none: create_hr_case was not called successfully)" : draft.arguments());
        return delegate.judge(scenario, new AgentResult(text, result.stopReason(), result.trajectory(), result.usage(),
                result.duration(), result.flowId(), result.transcript(), result.error()));
    }
}
