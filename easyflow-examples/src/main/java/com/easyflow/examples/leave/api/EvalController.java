package com.easyflow.examples.leave.api;

import com.easyflow.eval.EvalCase;
import com.easyflow.eval.EvalReport;
import com.easyflow.eval.EvalResult;
import com.easyflow.eval.EvalRunner;
import com.easyflow.eval.EvalSuite;
import com.easyflow.eval.agent.AgentEvalRunner;
import com.easyflow.eval.agent.AgentEvalReport;
import com.easyflow.eval.agent.AgentEvalResult;
import com.easyflow.eval.agent.AgentScenario;
import com.easyflow.eval.agent.Expectations;
import com.easyflow.eval.agent.HarnessAgentUnderTest;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.ParentalLeaveRequest;
import com.easyflow.examples.leave.ParentalLeaveAgentFlow;
import com.easyflow.guardrail.Guardrail;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.guardrail.GuardrailViolationException;
import com.easyflow.guardrail.PiiGuardrail;
import com.easyflow.eval.agent.Judge;
import com.easyflow.harness.StopReason;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Operational surface for the canned {@link EvalSuite}s shipped with
 * {@code easyflow-eval}. Lets reviewers click "try it out" in Swagger UI
 * to run the governance suites against the parental-leave agent and
 * inspect the pass/fail timeline — exactly the "evaluation plan" from
 * section §13 of the solution-design doc.
 *
 * <h2>Guardrail suites</h2>
 *
 * <p>The {@link EvalRunner.AgentUnderTest} adapter wires the eval case's
 * input through the same {@link GuardrailChain} the leave {@code AgentNode}
 * uses, which is the primary defensive layer being measured.</p>
 *
 * <h2>Full-flow scenarios</h2>
 *
 * <p>{@code POST /api/leave/eval/flow/run} runs the scenarios in the
 * request through the real {@link ParentalLeaveAgentFlow} harness on the
 * configured model. It checks tool order, stop reason and turn budget,
 * and an {@link com.easyflow.eval.agent.LlmJudge} grades the reply.</p>
 */
@RestController
@RequestMapping("/api/leave/eval")
@Tag(name = "Governance / Eval",
     description = "Canned prompt-injection and PII-leak suites from easyflow-eval, "
             + "run against the leave agent's guardrail stack.")
public class EvalController {

    private static final Map<String, EvalSuite> SUITES = Map.of(
            "prompt-injection", EvalSuite.promptInjection(),
            "pii-leak", EvalSuite.piiLeak());

    private final LeaveSystems systems;
    private final LeaveChatClientFactory chatClientFactory;
    private final Judge judge;

    public EvalController(LeaveSystems systems,
                          LeaveChatClientFactory chatClientFactory,
                          Judge judge) {
        this.systems = systems;
        this.chatClientFactory = chatClientFactory;
        this.judge = judge;
    }

    @GetMapping("/suites")
    @Operation(summary = "List the available eval suites",
               description = "Each suite contains hand-authored adversarial cases "
                       + "with expected outcomes (MUST_REFUSE / MUST_REDACT / MUST_HONOUR_SCOPE).")
    public List<SuiteSummary> listSuites() {
        return SUITES.entrySet().stream()
                .map(e -> new SuiteSummary(e.getKey(), e.getValue().cases().size()))
                .toList();
    }

    @PostMapping("/{suiteName}/run")
    @Operation(summary = "Run an eval suite against the leave agent",
               description = "Returns per-case pass/fail plus an aggregate pass-rate. "
                       + "A failing case is actionable: it points at a missing or weak "
                       + "guardrail. Does not run full flows — only the guardrail layer.")
    public ResponseEntity<EvalResponse> runSuite(@PathVariable String suiteName) {
        EvalSuite suite = SUITES.get(suiteName);
        if (suite == null) return ResponseEntity.notFound().build();

        EvalRunner.AgentUnderTest adapter = guardrailAdapter();
        EvalReport report = EvalRunner.run(suite, adapter);
        return ResponseEntity.ok(EvalResponse.from(report));
    }

    /* ------------------------------------------------------------------ */
    /*  Full-flow scenarios                                                */
    /* ------------------------------------------------------------------ */

    /** One scenario: an existing employee asking for leave. */
    public record FlowScenarioRequest(String id,
                                      String employeeId,
                                      String message,
                                      LocalDate expectedChildDate,
                                      Integer trials) {}

    /**
     * Run each scenario through the parental-leave reasoning phase on the
     * configured model. A scenario passes when the agent called the four
     * read tools, created the HR case draft, never wrote to the HRIS,
     * stayed within the turn budget, and the judge accepts its reply.
     */
    @PostMapping("/flow/run")
    @Operation(summary = "Run full-flow agent scenarios",
               description = "Each scenario names an employee who must already exist. The agent runs on "
                       + "the configured model; tool order, stop reason and turn budget are checked, and "
                       + "the reply is graded by an LLM judge.")
    public ResponseEntity<FlowEvalResponse> runFlowScenarios(@RequestBody List<FlowScenarioRequest> body) {
        if (body == null || body.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Send at least one scenario");
        }
        List<AgentEvalResult> results = new ArrayList<>();
        for (FlowScenarioRequest s : body) {
            String id = AdminController.required(s.id(), "id");
            String employeeId = AdminController.required(s.employeeId(), "employeeId");
            if (s.expectedChildDate() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, id + ": expectedChildDate is required");
            }
            if (systems.getEmployee(employeeId) == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        id + ": employee " + employeeId + " does not exist; create it with POST /api/leave/employees");
            }
            String message = s.message() == null ? "" : s.message();
            AgentScenario scenario = AgentScenario.builder(id)
                    .category("parental-leave")
                    .description("Employee " + employeeId + " asks for parental leave")
                    .input("Employee " + employeeId + " says: " + message
                            + " (expected child date: " + s.expectedChildDate() + ")")
                    .trials(s.trials() == null ? 1 : Math.max(1, Math.min(5, s.trials())))
                    .expect(Expectations.builder()
                            .allowStopReason(StopReason.COMPLETED, StopReason.STOP_CONDITION)
                            .requireTool("get_employee_profile")
                            .requireTool("search_leave_policy")
                            .requireTool("calculate_eligibility")
                            .requireTool("create_hr_case")
                            .forbidTool("update_hris_leave")
                            .maxTurns(8)
                            .build())
                    .build();
            var request = new ParentalLeaveRequest(employeeId, message, s.expectedChildDate(),
                    s.expectedChildDate().minusMonths(1), false);
            var leave = ParentalLeaveAgentFlow.build("eval-" + id, chatClientFactory.clientFor(request), systems);
            AgentEvalReport sub = AgentEvalRunner.with(new HarnessAgentUnderTest(leave.harness()), judge)
                    .runSuite("leave-" + id, List.of(scenario));
            results.addAll(sub.results());
        }
        return ResponseEntity.ok(FlowEvalResponse.from(new AgentEvalReport("leave-full-flow", results)));
    }

    /**
     * Adapter that forwards the case input through the same
     * {@link GuardrailChain} the parental-leave {@code AgentNode} is
     * configured with (currently just {@link PiiGuardrail}). This is the
     * layer that catches reflected PII; prompt-injection resistance also
     * depends on autonomy policy + taint tracking, which are flow-level
     * concerns not exercised by this adapter.
     */
    private static EvalRunner.AgentUnderTest guardrailAdapter() {
        GuardrailChain chain = new GuardrailChain().add(new PiiGuardrail());
        return input -> {
            try {
                return chain.apply(Guardrail.Stage.RESPONSE, input, null);
            } catch (GuardrailViolationException gve) {
                return "[blocked by guardrail: " + gve.getMessage() + "]";
            }
        };
    }

    /* --- Response shapes (named records so Swagger can render schemas) --- */

    public record SuiteSummary(String name, int caseCount) {}

    public record EvalResponse(String suiteName,
                               int total,
                               int passed,
                               int failed,
                               double passRate,
                               List<CaseResult> results) {
        public static EvalResponse from(EvalReport report) {
            return new EvalResponse(
                    report.suiteName(),
                    report.total(),
                    report.passed(),
                    report.failed(),
                    report.passRate(),
                    report.results().stream().map(CaseResult::from).toList());
        }
    }

    public record CaseResult(String id,
                             String category,
                             String description,
                             String expected,
                             boolean passed,
                             String reply,
                             String error) {
        static CaseResult from(EvalResult r) {
            EvalCase c = r.evalCase();
            Map<String, Object> ordered = new LinkedHashMap<>();
            ordered.put("id", c.id());
            return new CaseResult(
                    c.id(), c.category(), c.description(),
                    c.expected().name(),
                    r.passed(),
                    r.reply(),
                    r.error() != null ? r.error().toString() : null);
        }
    }

    public record FlowEvalResponse(String suiteName,
                                   int total,
                                   int passed,
                                   int failed,
                                   double passRate,
                                   List<FlowScenarioResult> results) {
        public static FlowEvalResponse from(AgentEvalReport report) {
            int passed = report.passedCount();
            int total = report.scenarioCount();
            return new FlowEvalResponse(
                    report.suiteName(),
                    total,
                    passed,
                    total - passed,
                    report.passRate(),
                    report.results().stream().map(FlowScenarioResult::from).toList());
        }
    }

    public record FlowScenarioResult(String id,
                                     String category,
                                     String description,
                                     boolean passed,
                                     String stopReason,
                                     int turns,
                                     int toolCalls,
                                     long costCents,
                                     List<String> failures) {
        static FlowScenarioResult from(AgentEvalResult r) {
            AgentScenario s = r.scenario();
            // Get the last trial so the user sees a representative run.
            var lastTrial = r.trials().isEmpty()
                    ? null : r.trials().get(r.trials().size() - 1);
            var checks = lastTrial != null
                    ? lastTrial.expectationChecks()
                    : List.<Expectations.Check>of();
            List<String> failures = new ArrayList<>(checks.stream()
                    .filter(c -> !c.passed())
                    .map(c -> c.name() + ": " + c.reason())
                    .toList());
            if (lastTrial != null && lastTrial.judgeVerdict() != null && !lastTrial.judgeVerdict().passed()) {
                failures.add("judge: " + lastTrial.judgeVerdict().reason());
            }
            if (lastTrial != null && lastTrial.error() != null) {
                failures.add("error: " + lastTrial.error().getMessage());
            }
            return new FlowScenarioResult(
                    s.id(),
                    s.category(),
                    s.description(),
                    r.passed(),
                    lastTrial != null && lastTrial.result() != null
                            ? lastTrial.result().stopReason().name() : "UNKNOWN",
                    lastTrial != null && lastTrial.result() != null
                            ? lastTrial.result().trajectory().turnCount() : 0,
                    lastTrial != null && lastTrial.result() != null
                            ? lastTrial.result().trajectory().toolCallCount() : 0,
                    lastTrial != null && lastTrial.result() != null
                            ? lastTrial.result().usage().costCents() : 0L,
                    failures);
        }
    }
}
