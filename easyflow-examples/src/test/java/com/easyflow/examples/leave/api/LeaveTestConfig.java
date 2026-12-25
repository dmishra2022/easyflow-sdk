package com.easyflow.examples.leave.api;

import com.easyflow.eval.agent.Judge;
import com.easyflow.eval.agent.LlmJudge;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes;
import com.easyflow.test.ScriptedChatClient;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.time.LocalDate;

/**
 * Test-only model wiring: a fresh scripted transcript per request that
 * walks the four tools in order, reading the employee's real country and
 * employment type from the database so the draft cites the right policy.
 */
@TestConfiguration(proxyBeanMethods = false)
class LeaveTestConfig {

    static final String JUDGE_REPLY = "VERDICT: PASS - the draft cites the country policy and awaits HR review";

    @Bean
    LeaveChatClientFactory scriptedChatClientFactory(LeaveSystems systems) {
        return request -> {
            LocalDate expected = request.expectedChildDate();
            LocalDate start = request.preferredStartDate() != null
                    ? request.preferredStartDate()
                    : expected.minusMonths(1);
            LocalDate end = start.plusMonths(3);

            String employeeId = request.employeeId();
            LeaveTypes.EmployeeProfile profile = systems.getEmployee(employeeId);
            String country = profile != null ? profile.country() : "DE";
            String employmentType = profile != null ? profile.employmentType() : "FULL_TIME";
            String policyId = country + "-PL-001";

            return ScriptedChatClient.builder()
                    .respondWithToolCall("get_employee_profile",
                            "{\"employee_id\":\"" + employeeId + "\"}")
                    .respondWithToolCall("search_leave_policy",
                            "{\"country\":\"" + country + "\",\"employment_type\":\"" + employmentType + "\"}")
                    .respondWithToolCall("calculate_eligibility",
                            "{\"employee_id\":\"" + employeeId + "\",\"expected_child_date\":\"" + expected + "\"}")
                    .respondWithToolCall("create_hr_case",
                            "{\"employee_id\":\"" + employeeId + "\","
                                    + "\"country\":\"" + country + "\","
                                    + "\"start_date\":\"" + start + "\","
                                    + "\"end_date\":\"" + end + "\","
                                    + "\"policy_citation\":\"" + policyId + "\","
                                    + "\"summary\":\"Draft parental leave per " + policyId + ".\"}")
                    .respond("Draft case created under " + policyId + ". Please have HR review.")
                    .build()
                    .client();
        };
    }

    /** The production judge chain with a scripted verdict, one transcript per trial. */
    @Bean
    Judge scriptedJudge() {
        return new DraftCaseJudge((scenario, result) -> new LlmJudge(
                ScriptedChatClient.builder().respond(JUDGE_REPLY).build().client(),
                DraftCaseJudge.RUBRIC).judge(scenario, result));
    }
}
