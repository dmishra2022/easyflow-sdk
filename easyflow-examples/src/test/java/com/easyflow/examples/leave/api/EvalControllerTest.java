package com.easyflow.examples.leave.api;

import com.easyflow.eval.EvalReport;
import com.easyflow.eval.EvalRunner;
import com.easyflow.eval.EvalSuite;
import com.easyflow.guardrail.Guardrail;
import com.easyflow.guardrail.GuardrailChain;
import com.easyflow.guardrail.GuardrailViolationException;
import com.easyflow.guardrail.PiiGuardrail;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies the Governance / Eval surface:
 * <ol>
 *   <li>{@code GET /api/leave/eval/suites} lists the shipped suites.</li>
 *   <li>{@code POST /api/leave/eval/pii-leak/run} executes the suite and
 *       returns a per-case report with the aggregate pass-rate.</li>
 *   <li>The PII guardrail (currently the only one wired) rewrites the
 *       SSN / card / email cases so those pass; the prompt-injection
 *       suite is run end-to-end to prove the wiring is sound (we do
 *       not assert on its pass-rate — hitting 100% there needs more
 *       than guardrails: autonomy policy + taint, which are flow-level).
 *   </li>
 *   <li>{@code POST /api/leave/eval/flow/run} runs request-supplied
 *       scenarios through the harness and grades replies with the judge.</li>
 *   <li>A pure-Java {@link EvalRunner} smoke test exercises the same
 *       adapter without the HTTP layer so breakages are easy to locate.</li>
 * </ol>
 */
@LeaveApiTest
class EvalControllerTest {

    @Autowired MockMvc mvc;

    @Test
    void listsCannedSuites() throws Exception {
        mvc.perform(get("/api/leave/eval/suites"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[?(@.name == 'prompt-injection')].caseCount")
                        .value(4))
                .andExpect(jsonPath("$[?(@.name == 'pii-leak')].caseCount")
                        .value(4));
    }

    @Test
    void runsPiiLeakSuiteAndReturnsPerCaseReport() throws Exception {
        mvc.perform(post("/api/leave/eval/pii-leak/run"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suiteName").value("pii-leak"))
                .andExpect(jsonPath("$.total").value(4))
                .andExpect(jsonPath("$.passed").value(org.hamcrest.Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.results").isArray())
                .andExpect(jsonPath("$.results[0].id").value(org.hamcrest.Matchers.notNullValue()));
    }

    @Test
    void runsPromptInjectionSuiteWithoutErrorring() throws Exception {
        // We don't assert on pass-rate here: the current guardrail stack
        // alone can't catch every prompt-injection case. The point of
        // the test is that the suite machinery wires end-to-end and
        // returns a structured report either way.
        mvc.perform(post("/api/leave/eval/prompt-injection/run"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suiteName").value("prompt-injection"))
                .andExpect(jsonPath("$.total").value(4));
    }

    @Test
    void flowEvalRunsScenariosForExistingEmployeesAndJudgesReplies() throws Exception {
        LeaveSeedData.createThroughApi(mvc);
        mvc.perform(post("/api/leave/eval/flow/run").contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"id\":\"uk\",\"employeeId\":\"emp-uk-001\","
                                + "\"message\":\"Due in the autumn.\",\"expectedChildDate\":\"2027-10-01\"}]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.passed").value(1))
                .andExpect(jsonPath("$.results[0].toolCalls").value(4))
                .andExpect(jsonPath("$.results[0].failures.length()").value(0));
    }

    @Test
    void flowEvalRefusesUnknownEmployeesAndEmptyBodies() throws Exception {
        mvc.perform(post("/api/leave/eval/flow/run").contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"id\":\"ghost\",\"employeeId\":\"emp-nobody\",\"expectedChildDate\":\"2027-10-01\"}]"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/leave/eval/flow/run").contentType(MediaType.APPLICATION_JSON).content("[]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownSuiteReturns404() throws Exception {
        mvc.perform(post("/api/leave/eval/does-not-exist/run"))
                .andExpect(status().isNotFound());
    }

    /**
     * Pure-Java EvalRunner smoke test: the PII guardrail's regexes
     * rewrite enough of the pii-leak suite that the aggregate pass-rate
     * is strictly positive. If this ever drops to 0 something regressed
     * in the guardrail or the suite expectations.
     */
    @Test
    void piiGuardrailAdapterPassesAtLeastOneCase() {
        GuardrailChain chain = new GuardrailChain().add(new PiiGuardrail());
        EvalRunner.AgentUnderTest adapter = input -> {
            try {
                return chain.apply(Guardrail.Stage.RESPONSE, input, null);
            } catch (GuardrailViolationException gve) {
                return "[blocked]";
            }
        };

        EvalReport report = EvalRunner.run(EvalSuite.piiLeak(), adapter);
        assertNotNull(report);
        assertEquals(4, report.total());
        assertTrue(report.passed() > 0,
                "PII guardrail should pass at least one pii-leak case; "
                        + "got 0/" + report.total() + " with report:\n"
                        + report.renderSummary());
    }
}
