package com.easyflow.examples.leave.tools;

import com.easyflow.agent.Tool;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.EligibilityResult;
import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.examples.leave.LeaveTypes.PolicyEntry;
import com.easyflow.tool.ToolInvocationContext;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * Deterministic eligibility calculator.
 *
 * <p>This is the <em>rules</em> half of the "determinism boundary": the
 * model may <em>ask</em> for an eligibility check but it does not decide
 * one. The result is computed from the employee profile + country policy
 * entitlement with a pure Java function, so the same inputs always
 * produce the same output and the calculation is independently testable
 * without the LLM.</p>
 *
 * <p>The computed result is also written back onto the shared
 * {@link FlowContext} under {@link #ELIGIBILITY_RESULT} so that the
 * downstream approval + fulfilment steps can consume it as a typed value
 * rather than re-parsing the tool's JSON response.</p>
 */
public final class CalculateEligibilityTool implements Tool {

    /** Attribute slot for the computed {@link EligibilityResult}. */
    public static final String ELIGIBILITY_RESULT = "leave.eligibility";

    private final LeaveSystems systems;

    public CalculateEligibilityTool(LeaveSystems systems) {
        this.systems = systems;
    }

    @Override public String getName() { return "calculate_eligibility"; }

    @Override public String getDescription() {
        return "Compute eligibility, entitlement weeks, earliest and latest start "
                + "dates for a given employee and expected child date. Pure rules, no LLM.";
    }

    @Override public String argumentSchema() {
        return "{\"type\":\"object\",\"properties\":{"
                + "\"employee_id\":{\"type\":\"string\"},"
                + "\"expected_child_date\":{\"type\":\"string\",\"format\":\"date\"}},"
                + "\"required\":[\"employee_id\",\"expected_child_date\"],"
                + "\"additionalProperties\":false}";
    }

    @Override
    public String execute(Map<String, Object> arguments) throws Exception {
        return execute(arguments, ToolInvocationContext.empty());
    }

    @Override
    public String execute(Map<String, Object> arguments,
                          ToolInvocationContext invocation) throws Exception {
        String employeeId = (String) arguments.get("employee_id");
        String dateString = (String) arguments.get("expected_child_date");
        if (employeeId == null || dateString == null) {
            return "{\"error\":\"employee_id and expected_child_date are required\"}";
        }
        LocalDate expected;
        try {
            expected = LocalDate.parse(dateString);
        } catch (DateTimeParseException dpe) {
            return "{\"error\":\"expected_child_date must be ISO yyyy-MM-dd\"}";
        }

        EmployeeProfile profile = systems.getEmployee(employeeId);
        if (profile == null) {
            EligibilityResult denied = new EligibilityResult(
                    false, 0, null, null, "profile not found");
            store(denied);
            return render(denied);
        }

        List<PolicyEntry> policies = systems.searchPolicies(
                profile.country(), profile.employmentType());
        if (policies.isEmpty()) {
            EligibilityResult denied = new EligibilityResult(
                    false, 0, null, null,
                    "no governed policy for country " + profile.country());
            store(denied);
            return render(denied);
        }

        int entitlementWeeks = policies.get(0).entitlementWeeks();
        LocalDate earliest = LeaveSystems.earliestStartFor(expected);
        LocalDate latest = LeaveSystems.latestStartFor(expected);
        EligibilityResult result = new EligibilityResult(
                true, entitlementWeeks, earliest, latest,
                "eligible per " + policies.get(0).id());
        store(result);
        return render(result);
    }

    private void store(EligibilityResult result) {
        FlowContext<?> shared = Node.currentFlowContext();
        if (shared != null) {
            shared.setAttribute(ELIGIBILITY_RESULT, result);
        }
    }

    private static String render(EligibilityResult result) {
        return "{\"eligible\":" + result.eligible()
                + ",\"entitlement_weeks\":" + result.entitlementWeeks()
                + ",\"earliest_start\":\""
                + (result.earliestStart() != null ? result.earliestStart() : "")
                + "\",\"latest_start\":\""
                + (result.latestStart() != null ? result.latestStart() : "")
                + "\",\"reason\":\"" + result.reason() + "\"}";
    }
}
