package com.easyflow.examples.leave;

import com.easyflow.core.FlowContext;
import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.LeaveTypes.ParentalLeaveRequest;
import com.easyflow.examples.leave.nodes.CreatePayrollTaskNode;
import com.easyflow.examples.leave.nodes.UpdateHrisLeaveNode;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;
import com.easyflow.idempotency.Compensations;
import com.easyflow.idempotency.IdempotencyLedger;
import com.easyflow.persistence.FlowCheckpoint;
import com.easyflow.persistence.jdbc.JdbcFlowPersistence;
import com.easyflow.test.FakeChatClient;
import com.easyflow.test.FlowAssertions;
import com.easyflow.test.RecordingAuditSink;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end tests for the ServiceNow HRSD parental-leave reference flow.
 *
 * <p>Each test wires {@link ParentalLeaveAgentFlow} against a scripted
 * {@link FakeChatClient} (so the LLM is deterministic), a
 * {@link RecordingAuditSink} (so every observable side effect is
 * asserted on), and {@link LeaveSystems} on a fresh in-memory H2 database.</p>
 *
 * <p>The scripted conversation deliberately mimics the shape of a real
 * ReAct trace: {@code get_employee_profile} → {@code search_leave_policy}
 * → {@code calculate_eligibility} → {@code create_hr_case} → terminal
 * message. The flow then transitions to the human approval gate and the
 * deterministic fulfilment steps run on a plain Java branch.</p>
 */
class ParentalLeaveAgentFlowE2ETest {

    /* ------------------------------------------------------------------ */
    /*  Fixtures                                                           */
    /* ------------------------------------------------------------------ */

    private static final String EMPLOYEE_ID = "emp-42";
    private static final LocalDate EXPECTED = LocalDate.of(2027, 3, 15);
    private static final LocalDate START    = LocalDate.of(2027, 2, 15);
    private static final LocalDate END      = LocalDate.of(2027, 5, 24);

    private static LeaveSystems freshSystems() {
        return LeaveFixtures.systems().withEmployee(new EmployeeProfile(
                EMPLOYEE_ID, "DE", "FULL_TIME", 4, "mgr-7", "de-DE"));
    }

    private static ParentalLeaveRequest sampleRequest() {
        return new ParentalLeaveRequest(
                EMPLOYEE_ID,
                "I'm expecting a child in March and want to start leave mid-February.",
                EXPECTED, START, false);
    }

    /** The scripted LLM transcript that drives the reasoning loop. */
    private static ChatClient scriptedReasoningClient() {
        return FakeChatClient.scripted(
                FakeChatClient.toolCallResponse("get_employee_profile",
                        "{\"employee_id\":\"" + EMPLOYEE_ID + "\"}"),
                FakeChatClient.toolCallResponse("search_leave_policy",
                        "{\"country\":\"DE\",\"employment_type\":\"FULL_TIME\"}"),
                FakeChatClient.toolCallResponse("calculate_eligibility",
                        "{\"employee_id\":\"" + EMPLOYEE_ID
                        + "\",\"expected_child_date\":\"" + EXPECTED + "\"}"),
                FakeChatClient.toolCallResponse("create_hr_case",
                        "{\"employee_id\":\"" + EMPLOYEE_ID + "\","
                        + "\"country\":\"DE\","
                        + "\"start_date\":\"" + START + "\","
                        + "\"end_date\":\"" + END + "\","
                        + "\"policy_citation\":\"DE-PL-001\","
                        + "\"summary\":\"Draft parental leave per DE-PL-001.\"}"),
                FakeChatClient.textResponse(
                        "Draft case created. Please have HR review."));
    }

    private static ChatResponse[] arr(ChatResponse... rs) { return rs; }

    /* ================================================================== */
    /*  Test 1 — happy path                                                */
    /* ================================================================== */

    @Test
    void happyPath_approvedCreatesPayrollHrisAndNotification() throws Exception {
        LeaveSystems systems = freshSystems();
        try (RecordingAuditSink sink = RecordingAuditSink.install()) {
            ParentalLeaveAgentFlow leave = ParentalLeaveAgentFlow.build(
                    "leave-flow-" + UUID.randomUUID(),
                    scriptedReasoningClient(),
                    systems);

            FlowContext<Object> shared = leave.newContextFor(
                    sampleRequest(),
                    "hr-agent-9",
                    List.of("hr:read:profile"),
                    "acme-de",
                    "corr-abc",
                    null);

            // Approve on a background thread once the flow has reached
            // the gate; the gate exposes approve() which completes the
            // future the gate's exec() is blocked on.
            Executors.newSingleThreadExecutor().submit(() -> {
                waitUntil(() -> leave.approvalGate().getState()
                        != com.easyflow.control.ApprovalGateNode.State.PENDING
                        || isCurrentNodeApprovalGate(leave));
                leave.approvalGate().approve("hr-specialist-1");
            });

            leave.flow().run(shared);

            // -------- draft, payroll, HRIS and notification all happen
            LeaveCase draft = (LeaveCase) shared.getAttribute(
                    CreateHrCaseDraftTool.DRAFT_CASE);
            assertNotNull(draft, "draft case should have been created");
            assertEquals("DE", draft.country());
            assertEquals(START, draft.startDate());
            assertEquals("DE-PL-001", draft.policyCitation());

            assertEquals(1, systems.payrollTasks().size());
            assertEquals(1, systems.hrisUpdates().size());
            assertEquals(1, systems.notifications().size(),
                    "exactly one employee notification should fire on approval");
            assertEquals("LEAVE_APPROVED",
                    systems.notifications().get(0).kind());

            // -------- audit timeline
            FlowAssertions.assertEmitted(sink, "flow.start");
            FlowAssertions.assertEmitted(sink, "llm.prompt");
            FlowAssertions.assertEmitted(sink, "llm.response");
            FlowAssertions.assertToolCalled(sink, "get_employee_profile");
            FlowAssertions.assertToolCalled(sink, "search_leave_policy");
            FlowAssertions.assertToolCalled(sink, "calculate_eligibility");
            FlowAssertions.assertToolCalled(sink, "create_hr_case");
            FlowAssertions.assertEmitted(sink, "approval.decision");
            FlowAssertions.assertEmitted(sink, "idempotent.record");
            FlowAssertions.assertEmitted(sink, "flow.end");

            // -------- identity / correlation propagation
            boolean sawActor = sink.events().stream()
                    .anyMatch(e -> "hr-agent-9".equals(e.actorId()));
            assertTrue(sawActor,
                    "actor id should be propagated into audit events");
            boolean sawTenant = sink.events().stream()
                    .anyMatch(e -> "acme-de".equals(e.tenantId()));
            assertTrue(sawTenant,
                    "tenant id should be propagated into audit events");
        }
    }

    /* ================================================================== */
    /*  Test 2 — HR rejection: no payroll / HRIS writes happen             */
    /* ================================================================== */

    @Test
    void rejectedPath_producesNoPayrollOrHrisWrites() throws Exception {
        LeaveSystems systems = freshSystems();
        try (RecordingAuditSink sink = RecordingAuditSink.install()) {
            ParentalLeaveAgentFlow leave = ParentalLeaveAgentFlow.build(
                    "leave-flow-" + UUID.randomUUID(),
                    scriptedReasoningClient(),
                    systems);

            FlowContext<Object> shared = leave.newContextFor(
                    sampleRequest(),
                    EMPLOYEE_ID,
                    List.of(),
                    "acme-de",
                    "corr-rej",
                    null);

            Executors.newSingleThreadExecutor().submit(() -> {
                waitUntil(() -> isCurrentNodeApprovalGate(leave));
                leave.approvalGate().reject("hr-specialist-2",
                        "Please provide medical documentation first.");
            });

            leave.flow().run(shared);

            assertEquals(0, systems.payrollTasks().size(),
                    "rejection must prevent any payroll write");
            assertEquals(0, systems.hrisUpdates().size(),
                    "rejection must prevent any HRIS write");
            assertEquals(1, systems.notifications().size());
            assertEquals("LEAVE_REJECTED",
                    systems.notifications().get(0).kind());

            // Approval decision shows up on the audit trail with the
            // specialist's rejection reason.
            boolean sawRejection = sink.events().stream()
                    .anyMatch(e -> "approval.decision".equals(e.type())
                            && "rejected".equals(e.payload().get("decision")));
            assertTrue(sawRejection,
                    "approval.decision=rejected must be in the audit trail");
        }
    }

    /* ================================================================== */
    /*  Test 3 — pause at the approval gate, checkpoint to JDBC/H2, resume */
    /* ================================================================== */

    @Test
    void pauseAtApprovalGate_persistsToH2_andResumesCleanly() throws Exception {
        LeaveSystems systems = freshSystems();
        JdbcFlowPersistence persistence = h2Persistence();

        // ---- Phase 1: run until the flow pauses at the gate ----------
        String flowId = "leave-persist-" + UUID.randomUUID();
        ParentalLeaveAgentFlow first = ParentalLeaveAgentFlow.build(
                flowId, scriptedReasoningClient(), systems);

        FlowContext<Object> shared1 = first.newContextFor(
                sampleRequest(), EMPLOYEE_ID, List.of(),
                "acme-de", "corr-persist", null);

        // Schedule a pause the moment the flow reaches the gate; the
        // approve() is deliberately *not* called in this phase so the
        // flow is interrupted at the human-in-the-loop boundary.
        Executors.newSingleThreadExecutor().submit(() -> {
            waitUntil(() -> isCurrentNodeApprovalGate(first));
            first.flow().pause();
            // break the gate's blocking exec() so run() unwinds.
            first.approvalGate().approve("__system_pause_signal__");
        });

        first.flow().run(shared1);

        // Checkpoint the shared context (minus the already-removed
        // AgentContext, done by HandoffToApprovalNode) and shut the
        // first flow instance down.
        FlowCheckpoint checkpoint = first.flow()
                .createCheckpoint(persistence);
        assertNotNull(checkpoint.getCheckpointId());

        // The draft case must have survived.
        LeaveCase persistedDraft = (LeaveCase) shared1.getAttribute(
                CreateHrCaseDraftTool.DRAFT_CASE);
        assertNotNull(persistedDraft);

        // ---- Phase 2: a *new* flow instance resumes the checkpoint ---
        ParentalLeaveAgentFlow second = ParentalLeaveAgentFlow.build(
                flowId, scriptedReasoningClient(), systems);

        FlowCheckpoint loaded = persistence.load(
                checkpoint.getCheckpointId());
        assertNotNull(loaded);
        second.flow().resume(loaded);

        // On the resumed instance, approve for real this time.
        Executors.newSingleThreadExecutor().submit(() -> {
            waitUntil(() -> isCurrentNodeApprovalGate(second));
            second.approvalGate().approve("hr-specialist-resume");
        });
        second.flow().run(loaded.getState().getSharedContext());

        // Fulfilment ran exactly once across the two phases.
        assertEquals(1, systems.payrollTasks().size(),
                "resume must not produce a second payroll task");
        assertEquals(1, systems.hrisUpdates().size(),
                "resume must not produce a second HRIS update");
    }

    /* ================================================================== */
    /*  Test 4 — compensation: HRIS fails after payroll succeeded          */
    /* ================================================================== */

    @Test
    void hrisFailureAfterPayroll_runsRegisteredCompensation() throws Exception {
        LeaveSystems systems = freshSystems();
        try (RecordingAuditSink sink = RecordingAuditSink.install()) {
            ParentalLeaveAgentFlow leave = ParentalLeaveAgentFlow.build(
                    "leave-comp-" + UUID.randomUUID(),
                    scriptedReasoningClient(),
                    systems);

            FlowContext<Object> shared = leave.newContextFor(
                    sampleRequest(), EMPLOYEE_ID, List.of(),
                    "acme-de", "corr-comp", null);

            Executors.newSingleThreadExecutor().submit(() -> {
                waitUntil(() -> isCurrentNodeApprovalGate(leave));
                // Flip the HRIS failure injector *after* the gate accepts,
                // so payroll succeeds first and only HRIS throws.
                systems.failHrisOnNextCall(true);
                leave.approvalGate().approve("hr-specialist-4");
            });

            assertThrows(Exception.class, () -> leave.flow().run(shared),
                    "the HRIS failure should propagate");

            // Payroll ran once; the HRIS failure left zero updates behind.
            assertEquals(1, systems.writeCount("createPayrollTask"));
            assertEquals(0, systems.hrisUpdates().size());

            // Compensation registered for the payroll step is still on
            // the stack (the flow failed before any explicit rollback).
            // Call rollback explicitly to verify the saga wiring works
            // end-to-end: payroll should get cancelled.
            int ran = Compensations.rollback(shared);
            assertTrue(ran >= 1, "at least one compensation should run");
            assertEquals(0, systems.payrollTasks().size(),
                    "compensation should have cancelled the payroll task");

            // The ledger kept its idempotency entry for the payroll key —
            // this is what guarantees that a retried flow run against
            // the same compensation stack doesn't double-write.
            assertFalse(IdempotencyLedger.snapshot(shared).isEmpty(),
                    "idempotency ledger retains the payroll key for replay");
        }
    }

    /* ------------------------------------------------------------------ */
    /*  Helpers                                                            */
    /* ------------------------------------------------------------------ */

    private static boolean isCurrentNodeApprovalGate(ParentalLeaveAgentFlow leave) {
        var current = leave.flow().getCurrentNode();
        return current != null && "ApprovalGate".equals(current.getName());
    }

    /** Spin-wait briefly for a predicate, up to 2 s. */
    private static void waitUntil(java.util.function.BooleanSupplier cond) {
        long deadline = System.currentTimeMillis() + 2000;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            try { Thread.sleep(10); }
            catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static JdbcFlowPersistence h2Persistence() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:leave-" + UUID.randomUUID()
                + ";DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        JdbcFlowPersistence persistence = new JdbcFlowPersistence(ds);
        persistence.initSchema();
        return persistence;
    }
}
