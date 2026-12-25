package com.easyflow.examples.leave.api;

import com.easyflow.examples.leave.LeaveSystems;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end HTTP test of the parental-leave API. Boots the full Spring
 * context (controller, runtime, scripted ChatClient, the JDBC audit sink
 * and LeaveSystems on H2) and drives the complete happy-path flow
 * through {@link MockMvc}:
 *
 * <ol>
 *   <li>seed employee</li>
 *   <li>start leave request → get a {@code flowId}</li>
 *   <li>poll status until the gate is PENDING</li>
 *   <li>approve → gate unblocks, fulfilment runs</li>
 *   <li>assert the systems snapshot shows payroll + HRIS + notification writes</li>
 *   <li>assert the audit timeline contains the expected event types</li>
 * </ol>
 */
@LeaveApiTest
class LeaveApiApplicationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    LeaveSystems systems;

    @Autowired
    LeaveRuntime runtime;

    @Autowired
    JdbcAuditSink audit;

    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void policies() throws Exception {
        LeaveSeedData.createThroughApi(mvc);
    }

    @Test
    void startApproveAndInspect() throws Exception {
        // Reset shared state so this test is independent of any run order.
        audit.clear();

        // 1. seed employee
        mvc.perform(post("/api/leave/employees")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"emp-7\",\"country\":\"DE\",\"employmentType\":\"FULL_TIME\",\"tenureYears\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.employeeId").value("emp-7"));

        // 2. start a leave request
        MvcResult started = mvc.perform(post("/api/leave/requests")
                        .header("X-Actor-Id", "emp-7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"emp-7\","
                                + "\"message\":\"I'm expecting a child in March.\","
                                + "\"expectedChildDate\":\"2027-03-15\","
                                + "\"preferredStartDate\":\"2027-02-15\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flowId", notNullValue()))
                .andReturn();

        JsonNode startedBody = mapper.readTree(
                started.getResponse().getContentAsString());
        String flowId = startedBody.get("flowId").asText();
        assertNotNull(flowId);

        // 3. wait until the flow has walked the reasoning phase and
        //    blocked on the approval gate (polling is deliberate — the
        //    flow runs on a virtual thread).
        waitFor(() -> {
            try {
                var res = mvc.perform(get("/api/leave/requests/" + flowId))
                        .andReturn();
                JsonNode body = mapper.readTree(
                        res.getResponse().getContentAsString());
                return "ApprovalGate".equals(body.path("currentNodeName").asText())
                        && "PENDING".equals(body.path("approvalGateState").asText());
            } catch (Exception e) {
                return false;
            }
        });

        // Draft case should now be visible in the status endpoint.
        mvc.perform(get("/api/leave/requests/" + flowId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.employeeId").value("emp-7"))
                .andExpect(jsonPath("$.draft.country").value("DE"))
                .andExpect(jsonPath("$.draft.policyCitation").value("DE-PL-001"));

        // 4. approve
        int payrollBefore = systems.payrollTasks().size();
        int hrisBefore = systems.hrisUpdates().size();
        mvc.perform(post("/api/leave/requests/" + flowId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approver\":\"hr-specialist-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("approved"));

        // 5. wait for the fulfilment phase to finish
        waitFor(() -> systems.payrollTasks().size() > payrollBefore
                && systems.hrisUpdates().size() > hrisBefore);

        assertEquals(payrollBefore + 1, systems.payrollTasks().size(),
                "exactly one new payroll task should be created");
        assertEquals(hrisBefore + 1, systems.hrisUpdates().size(),
                "exactly one new HRIS update should be created");

        // 6. systems snapshot endpoint reports the writes
        mvc.perform(get("/api/leave/systems"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payrollTasks", notNullValue()))
                .andExpect(jsonPath("$.hrisUpdates", notNullValue()));

        // 7. audit endpoint renders the full timeline
        MvcResult auditRes = mvc.perform(get("/api/leave/requests/" + flowId + "/audit"))
                .andExpect(status().isOk())
                .andReturn();
        String auditJson = auditRes.getResponse().getContentAsString();
        assertTrue(auditJson.contains("\"approval.decision\""),
                "approval.decision event should be in the audit timeline");
        assertTrue(auditJson.contains("\"tool.call\""),
                "tool.call events should be in the audit timeline");
        assertTrue(auditJson.contains("\"idempotent.record\""),
                "idempotent.record event should be in the audit timeline");
        assertFalse(auditJson.contains("\"flow.error\""),
                "no flow.error should appear on the happy path");
    }

    @Test
    void rejectionShortCircuitsFulfilment() throws Exception {
        audit.clear();

        mvc.perform(post("/api/leave/employees")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"emp-rej\",\"country\":\"DE\",\"employmentType\":\"FULL_TIME\",\"tenureYears\":3}"))
                .andExpect(status().isOk());

        MvcResult started = mvc.perform(post("/api/leave/requests")
                        .header("X-Actor-Id", "emp-rej")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"employeeId\":\"emp-rej\","
                                + "\"message\":\"Need help with leave.\","
                                + "\"expectedChildDate\":\"2027-04-01\"}"))
                .andReturn();
        String flowId = mapper.readTree(
                started.getResponse().getContentAsString()).get("flowId").asText();

        waitFor(() -> {
            try {
                var r = mvc.perform(get("/api/leave/requests/" + flowId)).andReturn();
                JsonNode body = mapper.readTree(r.getResponse().getContentAsString());
                return "PENDING".equals(body.path("approvalGateState").asText());
            } catch (Exception e) { return false; }
        });

        int payrollBefore = systems.payrollTasks().size();

        mvc.perform(post("/api/leave/requests/" + flowId + "/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approver\":\"hr-specialist-2\",\"reason\":\"need medical docs\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("rejected"));

        // Give the virtual thread a moment to run NotifyRejection.
        waitFor(() -> {
            try {
                var r = mvc.perform(get("/api/leave/requests/" + flowId)).andReturn();
                JsonNode body = mapper.readTree(r.getResponse().getContentAsString());
                return "COMPLETED".equals(body.path("status").asText());
            } catch (Exception e) { return false; }
        });

        assertEquals(payrollBefore, systems.payrollTasks().size(),
                "rejection must not produce new payroll writes");
    }

    /** Spin-wait on a condition for up to 3s. */
    private static void waitFor(java.util.function.BooleanSupplier cond) throws Exception {
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(25);
        }
        throw new AssertionError("timed out waiting for condition");
    }
}
