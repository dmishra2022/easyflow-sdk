package com.easyflow.examples.leave.api;

import com.easyflow.examples.leave.LeaveSystems;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Drives the admin endpoints and the scenario corpus through
 * {@link MockMvc} against the H2 tables. Each test resets and recreates
 * the records first, so ordering does not matter.
 */
@LeaveApiTest
class AdminControllerTest {

    @Autowired MockMvc mvc;
    @Autowired LeaveSystems systems;
    @Autowired JdbcTemplate jdbc;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void freshRecords() throws Exception {
        mvc.perform(post("/api/leave/admin/reset")).andExpect(status().isOk());
        LeaveSeedData.createThroughApi(mvc);
    }

    @Test
    void recordsCreatedThroughTheApiAreStoredInTables() throws Exception {
        mvc.perform(get("/api/leave/admin/employees"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$[?(@.employeeId == 'emp-uk-001')].country").value("UK"));
        mvc.perform(get("/api/leave/admin/policies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == 'UK-PL-001')].entitlementWeeks").value(52));

        assertEquals(7, jdbc.queryForObject("SELECT COUNT(*) FROM leave_employee", Integer.class));
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM leave_policy", Integer.class));

        mvc.perform(post("/api/leave/admin/policies").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"UK-PL-001\",\"country\":\"uk\",\"employmentType\":\"full_time\","
                                + "\"entitlementWeeks\":39,\"bodyText\":\"Statutory pay weeks.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.country").value("UK"));
        assertEquals(39, systems.searchPolicies("UK", "FULL_TIME").get(0).entitlementWeeks(),
                "posting an existing id replaces the policy");
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM leave_policy", Integer.class));
    }

    @Test
    void rejectsIncompleteRecords() throws Exception {
        mvc.perform(post("/api/leave/employees").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"emp-x\",\"employmentType\":\"FULL_TIME\",\"tenureYears\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/leave/admin/policies").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"FR-PL-001\",\"country\":\"FR\",\"employmentType\":\"FULL_TIME\","
                                + "\"entitlementWeeks\":0,\"bodyText\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/leave/requests").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"emp-uk-001\",\"message\":\"no date\"}"))
                .andExpect(status().isBadRequest());
        assertEquals(null, systems.getEmployee("emp-x"));
    }

    @Test
    void seedAndScenarioEndpointsAreGone() throws Exception {
        mvc.perform(post("/api/leave/admin/seed")).andExpect(status().isNotFound());
        mvc.perform(get("/api/leave/admin/scenarios")).andExpect(status().isNotFound());
    }

    @Test
    void deletesAPolicy() throws Exception {
        mvc.perform(delete("/api/leave/admin/policies/US-PL-001")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/leave/admin/policies/US-PL-001")).andExpect(status().isNotFound());
        assertTrue(systems.searchPolicies("US", "FULL_TIME").isEmpty());
    }

    @Test
    void happyUkScenario() throws Exception {
        String ukBody = mapper.writeValueAsString(
                LeaveSeedData.requestBody(LeaveSeedData.scenario("happy-uk-fulltime")));

        MvcResult started = mvc.perform(post("/api/leave/requests")
                        .header("X-Actor-Id", "emp-uk-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ukBody))
                .andExpect(status().isOk())
                .andReturn();
        String flowId = mapper.readTree(started.getResponse().getContentAsString()).get("flowId").asText();

        // The gate and the draft are set by different nodes; wait for both.
        waitFor(() -> gateIs(flowId, "PENDING") && hasDraft(flowId));
        mvc.perform(get("/api/leave/requests/" + flowId))
                .andExpect(jsonPath("$.draft.country").value("UK"))
                .andExpect(jsonPath("$.draft.policyCitation").value("UK-PL-001"));

        mvc.perform(post("/api/leave/requests/" + flowId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approver\":\"hr-specialist-1\"}"))
                .andExpect(status().isOk());

        waitFor(() -> systems.payrollTasks().size() == 1 && systems.hrisUpdates().size() == 1);
        assertEquals("emp-uk-001", jdbc.queryForObject(
                "SELECT employee_id FROM leave_payroll_task WHERE status = 'ACTIVE'", String.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM leave_audit_event WHERE flow_id = ? AND type = 'approval.decision'",
                Integer.class, flowId));
    }

    @Test
    void compensationScenarioCancelsPayrollOnHrisOutage() throws Exception {
        String compBody = mapper.writeValueAsString(
                LeaveSeedData.requestBody(LeaveSeedData.scenario("compensation-hris-outage")));

        mvc.perform(post("/api/leave/admin/simulate/hris-outage").param("on", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.on").value(true));

        MvcResult started = mvc.perform(post("/api/leave/requests")
                        .header("X-Actor-Id", "emp-de-002")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(compBody))
                .andExpect(status().isOk())
                .andReturn();
        String flowId = mapper.readTree(started.getResponse().getContentAsString()).get("flowId").asText();

        waitFor(() -> gateIs(flowId, "PENDING") && hasDraft(flowId));
        mvc.perform(post("/api/leave/requests/" + flowId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approver\":\"hr-chaos\"}"))
                .andExpect(status().isOk());

        // The HRIS write throws, LeaveRuntime rolls back, and the payroll task is cancelled.
        waitFor(() -> systems.writeCount("cancelPayrollTask") > 0 && "FAILED".equals(statusOf(flowId)));
        assertTrue(systems.payrollTasks().isEmpty());
        assertEquals("CANCELLED", jdbc.queryForObject(
                "SELECT status FROM leave_payroll_task WHERE employee_id = 'emp-de-002'", String.class));

        mvc.perform(get("/api/leave/admin/state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payrollCompensations", greaterThanOrEqualTo(1)));

        mvc.perform(post("/api/leave/admin/simulate/hris-outage").param("on", "false"))
                .andExpect(status().isOk());
    }

    @Test
    void resetDeletesEmployeesButKeepsPolicies() throws Exception {
        mvc.perform(post("/api/leave/admin/reset"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeesCleared", greaterThan(0)))
                .andExpect(jsonPath("$.failInjectorsCleared").value(true));

        assertEquals(0, systems.employeeIds().size());
        assertEquals(3, systems.allPolicies().size(), "policies must survive reset");
    }

    /* ------------------------------------------------------------------ */

    private boolean gateIs(String flowId, String expected) {
        return expected.equals(statusBody(flowId).path("approvalGateState").asText());
    }

    private boolean hasDraft(String flowId) {
        JsonNode draft = statusBody(flowId).path("draft");
        return !draft.isNull() && !draft.isMissingNode();
    }

    private String statusOf(String flowId) {
        return statusBody(flowId).path("status").asText();
    }

    private JsonNode statusBody(String flowId) {
        try {
            MvcResult r = mvc.perform(get("/api/leave/requests/" + flowId)).andReturn();
            return mapper.readTree(r.getResponse().getContentAsString());
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }

    private static void waitFor(java.util.function.BooleanSupplier cond) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(25);
        }
        throw new AssertionError("timed out waiting for condition");
    }
}
