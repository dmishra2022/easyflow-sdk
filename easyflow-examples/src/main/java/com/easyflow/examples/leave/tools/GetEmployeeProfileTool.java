package com.easyflow.examples.leave.tools;

import com.easyflow.agent.Tool;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.tool.ToolInvocationContext;

import java.util.Map;

/**
 * Returns the requested employee's profile from the HRIS.
 *
 * <p>Enforces least privilege: the tool only answers if the actor on the
 * {@link ToolInvocationContext} either matches the requested
 * {@code employee_id} ("fetch my own") or carries the
 * {@code hr:read:profile} scope ("HR specialist acting on behalf of the
 * employee"). Mirrors the "agent runs with the employee's own access"
 * principle from the solution design.</p>
 */
public final class GetEmployeeProfileTool implements Tool {

    private final LeaveSystems systems;

    public GetEmployeeProfileTool(LeaveSystems systems) {
        this.systems = systems;
    }

    @Override public String getName() { return "get_employee_profile"; }

    @Override public String getDescription() {
        return "Fetch the HRIS profile (country, employment type, tenure, manager) "
                + "for an employee by id. Caller must either be the employee or hold hr:read:profile.";
    }

    @Override public String argumentSchema() {
        return "{\"type\":\"object\",\"properties\":{\"employee_id\":{\"type\":\"string\"}},"
                + "\"required\":[\"employee_id\"],\"additionalProperties\":false}";
    }

    @Override
    public String execute(Map<String, Object> arguments) throws Exception {
        return execute(arguments, ToolInvocationContext.empty());
    }

    @Override
    public String execute(Map<String, Object> arguments,
                          ToolInvocationContext invocation) throws Exception {
        String employeeId = (String) arguments.get("employee_id");
        if (employeeId == null || employeeId.isBlank()) {
            return "{\"error\":\"employee_id is required\"}";
        }

        String actor = invocation.actorId().orElse(null);
        boolean selfLookup = employeeId.equals(actor);
        boolean hrAgent = invocation.hasScopes("hr:read:profile");
        if (!selfLookup && !hrAgent) {
            // Deliberately return a tool-level error (not throw) so the agent
            // can reason about the denial — the ACL violation is visible in
            // the audit trail as a tool.result with an error payload.
            return "{\"error\":\"actor '" + actor
                    + "' may not read profile '" + employeeId + "'\"}";
        }

        EmployeeProfile profile = systems.getEmployee(employeeId);
        if (profile == null) {
            return "{\"error\":\"profile not found\"}";
        }
        return "{\"employee_id\":\"" + profile.employeeId()
                + "\",\"country\":\"" + profile.country()
                + "\",\"employment_type\":\"" + profile.employmentType()
                + "\",\"tenure_years\":" + profile.tenureYears()
                + ",\"manager_id\":\"" + profile.managerId()
                + "\",\"locale\":\"" + profile.preferredLocale() + "\"}";
    }
}
