package com.easyflow.examples.leave.tools;

import com.easyflow.agent.Tool;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveTypes.EligibilityResult;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.tool.ToolInvocationContext;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Drafts the HR case the specialist will review and approve.
 *
 * <p>{@code trustedOnly=true}: the structured fields written here must
 * not carry attacker-controlled content from retrieved policy text or
 * uploaded documents. The free-text {@code summary} field is explicitly
 * allow-listed so the agent can still paraphrase policy wording into a
 * reader-friendly narrative.</p>
 *
 * <p>Also stores the draft on the {@link FlowContext} under
 * {@link #DRAFT_CASE} so downstream nodes (approval gate, fulfilment)
 * can read it without having to parse the tool response.</p>
 */
public final class CreateHrCaseDraftTool implements Tool {

    /** Attribute slot carrying the {@link LeaveCase} draft. */
    public static final String DRAFT_CASE = "leave.draftCase";

    @Override public String getName() { return "create_hr_case"; }

    @Override public String getDescription() {
        return "Create a draft parental-leave HR case. Writes a structured "
                + "record for the HR specialist to review; does not approve "
                + "the leave or change payroll.";
    }

    @Override public String argumentSchema() {
        return "{\"type\":\"object\",\"properties\":{"
                + "\"employee_id\":{\"type\":\"string\"},"
                + "\"country\":{\"type\":\"string\"},"
                + "\"start_date\":{\"type\":\"string\",\"format\":\"date\"},"
                + "\"end_date\":{\"type\":\"string\",\"format\":\"date\"},"
                + "\"policy_citation\":{\"type\":\"string\"},"
                + "\"summary\":{\"type\":\"string\"}},"
                + "\"required\":[\"employee_id\",\"country\",\"start_date\","
                + "\"end_date\",\"policy_citation\"],"
                + "\"additionalProperties\":false}";
    }

    @Override public boolean trustedOnly() { return true; }

    @Override
    public List<String> untrustedAwareArguments() {
        // The summary is a model-authored narrative that may paraphrase
        // untrusted policy text. The structured fields (dates, policy id,
        // employee id) must not carry tainted content.
        return List.of("summary");
    }

    @Override
    public String execute(Map<String, Object> arguments) throws Exception {
        return execute(arguments, ToolInvocationContext.empty());
    }

    @Override
    public String execute(Map<String, Object> arguments,
                          ToolInvocationContext invocation) throws Exception {
        String employeeId = (String) arguments.get("employee_id");
        String country = (String) arguments.get("country");
        LocalDate start = parseDate(arguments.get("start_date"));
        LocalDate end = parseDate(arguments.get("end_date"));
        String policyCitation = (String) arguments.get("policy_citation");
        String summary = (String) arguments.getOrDefault("summary", "");

        if (employeeId == null || country == null || start == null
                || end == null || policyCitation == null) {
            return "{\"error\":\"missing required field\"}";
        }

        FlowContext<?> shared = Node.currentFlowContext();
        EligibilityResult eligibility = shared != null
                ? (EligibilityResult) shared.getAttribute(
                        CalculateEligibilityTool.ELIGIBILITY_RESULT)
                : null;
        if (eligibility != null && !eligibility.eligible()) {
            return "{\"error\":\"cannot draft case: employee not eligible\"}";
        }
        if (eligibility != null) {
            if (start.isBefore(eligibility.earliestStart())
                    || start.isAfter(eligibility.latestStart())) {
                return "{\"error\":\"start_date outside permitted window ["
                        + eligibility.earliestStart() + ", "
                        + eligibility.latestStart() + "]\"}";
            }
        }

        LeaveCase leaveCase = new LeaveCase(
                "LC-" + UUID.randomUUID(),
                employeeId,
                country,
                start,
                end,
                policyCitation,
                summary);
        if (shared != null) {
            shared.setAttribute(DRAFT_CASE, leaveCase);
        }

        return "{\"case_id\":\"" + leaveCase.caseId()
                + "\",\"status\":\"DRAFT\"}";
    }

    private static LocalDate parseDate(Object v) {
        if (v == null) return null;
        try {
            return LocalDate.parse(v.toString());
        } catch (Exception e) {
            return null;
        }
    }
}
