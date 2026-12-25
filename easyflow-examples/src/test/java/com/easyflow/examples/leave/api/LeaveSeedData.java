package com.easyflow.examples.leave.api;

import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.examples.leave.LeaveTypes.PolicyEntry;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test corpus for the parental-leave API: three governed policies, seven
 * employees and eight scenarios. {@link #createThroughApi(MockMvc)} adds
 * the policies and employees with the same admin endpoints an operator
 * uses.
 *
 * <h2>Design</h2>
 *
 * <p>Every scenario is deliberately mapped to a <em>distinct branch</em>
 * of the agent flow so running the full catalogue exercises every path
 * the design doc called out:</p>
 *
 * <ul>
 *   <li>Happy approve — DE, UK, US (3 scenarios): exercises the full
 *       reasoning → gate → payroll → HRIS → notify path for each
 *       country, including the per-country policy citation.</li>
 *   <li>Reject (1 scenario): rejects at the gate; asserts no payroll /
 *       HRIS writes occur.</li>
 *   <li>Ineligible: contractor (no PART_TIME/CONTRACTOR policy),
 *       unknown country, and unknown employee (3 scenarios) — the
 *       deterministic eligibility rule returns ineligible with a
 *       specific reason in each case; visible in the audit timeline.</li>
 *   <li>Compensation (1 scenario): primes an HRIS outage so approval
 *       exercises the saga — payroll succeeds, HRIS fails, the
 *       registered compensation cancels the payroll task.</li>
 * </ul>
 *
 * <p>Dates are computed relative to {@link LocalDate#now()} so the
 * corpus never ages into "child due date is in the past" territory.</p>
 */
public final class LeaveSeedData {

    private LeaveSeedData() {}

    /**
     * One rigorously-chosen test case, with the exact HTTP body the
     * client should POST to {@code /api/leave/requests} and a hint about
     * what to do next and what to expect.
     */
    public record Scenario(
            String id,
            String description,
            String employeeId,
            LocalDate expectedChildDate,
            LocalDate preferredStartDate,
            String message,
            String expectedOutcome,
            String recommendedFollowUp
    ) {}

    /**
     * The employee corpus. 7 profiles across 4 countries and 3
     * employment types:
     *
     * <table>
     *   <caption>Employees created by {@link #createThroughApi(MockMvc)}</caption>
     *   <tr><th>Id</th><th>Country</th><th>Type</th><th>Role in test matrix</th></tr>
     *   <tr><td>emp-de-001</td><td>DE</td><td>FULL_TIME</td><td>Happy path + reject</td></tr>
     *   <tr><td>emp-de-002</td><td>DE</td><td>FULL_TIME</td><td>Compensation path</td></tr>
     *   <tr><td>emp-de-003</td><td>DE</td><td>CONTRACTOR</td><td>Ineligible (no CONTRACTOR policy)</td></tr>
     *   <tr><td>emp-uk-001</td><td>UK</td><td>FULL_TIME</td><td>Happy path, UK-PL-001</td></tr>
     *   <tr><td>emp-us-001</td><td>US</td><td>FULL_TIME</td><td>Happy path, US-PL-001</td></tr>
     *   <tr><td>emp-us-002</td><td>US</td><td>PART_TIME</td><td>Ineligible (no PART_TIME policy)</td></tr>
     *   <tr><td>emp-fr-001</td><td>FR</td><td>FULL_TIME</td><td>Ineligible (no FR policy)</td></tr>
     * </table>
     */
    public static List<EmployeeProfile> employees() {
        return List.of(
                new EmployeeProfile("emp-de-001", "DE", "FULL_TIME", 6, "mgr-de-01", "de-DE"),
                new EmployeeProfile("emp-de-002", "DE", "FULL_TIME", 2, "mgr-de-01", "de-DE"),
                new EmployeeProfile("emp-de-003", "DE", "CONTRACTOR", 1, "mgr-de-01", "de-DE"),
                new EmployeeProfile("emp-uk-001", "UK", "FULL_TIME", 4, "mgr-uk-01", "en-GB"),
                new EmployeeProfile("emp-us-001", "US", "FULL_TIME", 8, "mgr-us-01", "en-US"),
                new EmployeeProfile("emp-us-002", "US", "PART_TIME", 2, "mgr-us-01", "en-US"),
                new EmployeeProfile("emp-fr-001", "FR", "FULL_TIME", 3, "mgr-fr-01", "fr-FR"));
    }

    /** Pseudo-employee id used by the "unknown employee" scenario — intentionally not seeded. */
    public static final String UNKNOWN_EMPLOYEE_ID = "emp-does-not-exist";

    /**
     * The scenario catalogue. Dates are anchored to {@code today} so the
     * returned {@code expectedChildDate} is always a reasonable future
     * date regardless of when the demo is run.
     */
    public static List<Scenario> scenarios(LocalDate today) {
        LocalDate inFourMonths = today.plusMonths(4);
        LocalDate inFiveMonths = today.plusMonths(5);
        LocalDate inSixMonths = today.plusMonths(6);

        return List.of(
                new Scenario(
                        "happy-de-fulltime",
                        "DE full-time employee, due in ~5 months. Scripted trace walks "
                                + "all 4 tools, drafts a case citing DE-PL-001. Approve to see "
                                + "payroll + HRIS + notification counters bump by one.",
                        "emp-de-001",
                        inFiveMonths,
                        inFiveMonths.minusMonths(1),
                        "I am expecting a child; I would like to start parental leave "
                                + "about a month before the due date.",
                        "approve",
                        "POST /api/leave/requests/{flowId}/approve, then "
                                + "GET /api/leave/systems to see the +1 writes."),
                new Scenario(
                        "happy-uk-fulltime",
                        "UK full-time, due in ~4 months. 52-week UK statutory entitlement; "
                                + "the draft should cite UK-PL-001.",
                        "emp-uk-001",
                        inFourMonths,
                        inFourMonths.minusMonths(1),
                        "I am due in four months and would like to request UK statutory "
                                + "maternity leave.",
                        "approve",
                        "POST /api/leave/requests/{flowId}/approve"),
                new Scenario(
                        "happy-us-fulltime",
                        "US full-time, due in ~6 months. 12-week FMLA; draft cites US-PL-001.",
                        "emp-us-001",
                        inSixMonths,
                        inSixMonths.minusMonths(1),
                        "Requesting FMLA parental leave for a child due in six months.",
                        "approve",
                        "POST /api/leave/requests/{flowId}/approve"),
                new Scenario(
                        "reject-de-fulltime",
                        "Same path as happy-de-fulltime but reject at the gate instead. "
                                + "Asserts the determinism boundary: no payroll or HRIS writes "
                                + "after a rejection; only a NotifyRejection notification is sent.",
                        "emp-de-001",
                        inFiveMonths,
                        inFiveMonths.minusMonths(1),
                        "Requesting German parental leave; please process.",
                        "reject",
                        "POST /api/leave/requests/{flowId}/reject with "
                                + "{\"approver\":\"hr-specialist\",\"reason\":\"need medical certificate\"}"),
                new Scenario(
                        "ineligible-contractor",
                        "DE contractor. The policy KB has no CONTRACTOR entry, so "
                                + "calculate_eligibility returns eligible=false, reason='no "
                                + "governed policy for country DE'. The scripted trace still "
                                + "drafts a case (determinism of the scripted trace, not the "
                                + "flow); the audit timeline shows the ineligible calculation.",
                        "emp-de-003",
                        inFiveMonths,
                        inFiveMonths.minusMonths(1),
                        "I'm a contractor; am I entitled to parental leave?",
                        "ineligible (no CONTRACTOR policy)",
                        "GET /api/leave/requests/{flowId}/audit — find the "
                                + "calculate_eligibility tool.call event and inspect eligible=false."),
                new Scenario(
                        "ineligible-unknown-country",
                        "FR employee. The policy KB has no FR entries. Eligibility: "
                                + "'no governed policy for country FR'.",
                        "emp-fr-001",
                        inFiveMonths,
                        inFiveMonths.minusMonths(1),
                        "Requesting parental leave in France.",
                        "ineligible (no FR policy)",
                        "GET /api/leave/requests/{flowId}/audit"),
                new Scenario(
                        "ineligible-unknown-employee",
                        "Employee id does not exist in the HRIS. "
                                + "calculate_eligibility returns 'profile not found'.",
                        UNKNOWN_EMPLOYEE_ID,
                        inFiveMonths,
                        inFiveMonths.minusMonths(1),
                        "Please process my parental leave.",
                        "ineligible (unknown employee)",
                        "GET /api/leave/requests/{flowId}/audit"),
                new Scenario(
                        "compensation-hris-outage",
                        "DE full-time but with an HRIS outage primed. Exercises the saga: "
                                + "payroll succeeds, HRIS fails, the registered compensation "
                                + "cancels the payroll task. Afterwards cancelPayrollTask >= 1 "
                                + "and the flow status is FAILED. Prime first with "
                                + "POST /api/leave/admin/simulate/hris-outage?on=true.",
                        "emp-de-002",
                        inFiveMonths,
                        inFiveMonths.minusMonths(1),
                        "Requesting German parental leave.",
                        "approve-but-compensate",
                        "1) POST /api/leave/admin/simulate/hris-outage?on=true  "
                                + "2) POST /api/leave/requests  "
                                + "3) POST /api/leave/requests/{flowId}/approve  "
                                + "4) GET /api/leave/systems — writeCounts.cancelPayrollTask "
                                + "should be >= 1."));
    }

    /** Governed policies for DE, UK and US full-time employees. */
    public static final List<PolicyEntry> POLICIES = List.of(
            new PolicyEntry("DE-PL-001", "DE", "FULL_TIME", 14,
                    "Germany statutory maternity+parental leave: 14 weeks "
                            + "fully-paid maternity + up to 36 months parental leave."),
            new PolicyEntry("UK-PL-001", "UK", "FULL_TIME", 52,
                    "UK statutory maternity leave: 52 weeks (26 ordinary + "
                            + "26 additional). Statutory pay for 39 of those weeks."),
            new PolicyEntry("US-PL-001", "US", "FULL_TIME", 12,
                    "US FMLA: 12 weeks of unpaid, job-protected leave in a 12-month "
                            + "period for the birth of a child."));

    private static final ObjectMapper JSON = new ObjectMapper();

    /** POST every policy and employee through the admin API. */
    public static void createThroughApi(MockMvc mvc) throws Exception {
        for (PolicyEntry p : POLICIES) {
            mvc.perform(post("/api/leave/admin/policies").contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(p)))
                    .andExpect(status().isOk());
        }
        for (EmployeeProfile e : employees()) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("employeeId", e.employeeId());
            body.put("country", e.country());
            body.put("employmentType", e.employmentType());
            body.put("tenureYears", e.tenureYears());
            body.put("managerId", e.managerId());
            body.put("locale", e.preferredLocale());
            mvc.perform(post("/api/leave/employees").contentType(MediaType.APPLICATION_JSON)
                            .content(JSON.writeValueAsString(body)))
                    .andExpect(status().isOk());
        }
    }

    /** The JSON body to POST to {@code /api/leave/requests} for a scenario. */
    public static Map<String, Object> requestBody(Scenario s) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("employeeId", s.employeeId());
        body.put("message", s.message());
        body.put("expectedChildDate", s.expectedChildDate().toString());
        body.put("preferredStartDate", s.preferredStartDate().toString());
        body.put("split", false);
        return body;
    }

    public static Scenario scenario(String id) {
        return scenarios(LocalDate.now()).stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new AssertionError("no scenario " + id));
    }
}
