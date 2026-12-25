package com.easyflow.examples.leave.api;

import com.easyflow.audit.AuditEvent;
import com.easyflow.control.ApprovalGateNode;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.LeaveTypes.ParentalLeaveRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * HTTP surface over the ServiceNow HRSD parental-leave reference flow.
 *
 * <h2>Endpoints</h2>
 * <ul>
 *   <li>{@code POST /api/leave/employees} — create or replace an employee
 *       profile in the HRIS table.</li>
 *   <li>{@code POST /api/leave/requests} — start a new leave flow.
 *       Returns the {@code flowId} and {@code caseId}; the flow runs on
 *       a virtual thread and blocks at the approval gate.</li>
 *   <li>{@code GET  /api/leave/requests/{flowId}} — status + draft case.</li>
 *   <li>{@code POST /api/leave/requests/{flowId}/approve} — HR approves.</li>
 *   <li>{@code POST /api/leave/requests/{flowId}/reject}  — HR rejects.</li>
 *   <li>{@code GET  /api/leave/requests/{flowId}/audit}   — audit timeline.</li>
 *   <li>{@code GET  /api/leave/systems} — payroll / HRIS / notification state.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/leave")
@Tag(name = "Parental Leave", description = "Start, approve/reject, and inspect parental-leave flows.")
public class LeaveController {

    private final LeaveRuntime runtime;
    private final JdbcAuditSink audit;

    public LeaveController(LeaveRuntime runtime, JdbcAuditSink audit) {
        this.runtime = runtime;
        this.audit = audit;
    }

    /* ------------------------------------------------------------------ */
    /*  Employees                                                          */
    /* ------------------------------------------------------------------ */

    public record EmployeeRequest(String employeeId,
                                      String country,
                                      String employmentType,
                                      Integer tenureYears,
                                      String managerId,
                                      String locale) {}

    @PostMapping("/employees")
    @Operation(summary = "Create or replace an employee profile",
               description = "employeeId, country, employmentType and tenureYears are required.")
    public ResponseEntity<EmployeeProfile> upsertEmployee(@RequestBody EmployeeRequest req) {
        if (req.tenureYears() == null || req.tenureYears() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "tenureYears must be zero or more");
        }
        EmployeeProfile profile = new EmployeeProfile(
                AdminController.required(req.employeeId(), "employeeId"),
                AdminController.required(req.country(), "country").toUpperCase(),
                AdminController.required(req.employmentType(), "employmentType").toUpperCase(),
                req.tenureYears(),
                req.managerId(),
                req.locale());
        runtime.systems().withEmployee(profile);
        return ResponseEntity.ok(profile);
    }

    /* ------------------------------------------------------------------ */
    /*  Requests                                                           */
    /* ------------------------------------------------------------------ */

    public record StartLeaveRequest(String employeeId,
                                    String message,
                                    LocalDate expectedChildDate,
                                    LocalDate preferredStartDate,
                                    Boolean split) {}

    public record StartLeaveResponse(String flowId,
                                     String caseId,
                                     String status,
                                     String approvalGateUrl) {}

    /**
     * Start a new parental-leave flow. The flow begins the reasoning
     * phase immediately on a virtual thread; this call returns as soon as
     * the registry is populated so callers can poll
     * {@code GET /api/leave/requests/{flowId}} for state transitions.
     */
    @PostMapping("/requests")
    @Operation(summary = "Start a new parental-leave flow",
               description = "Kicks off reasoning + tool-use on a virtual thread and returns "
                       + "the flowId immediately. The flow will block at ApprovalGate until "
                       + "/approve or /reject is called.")
    public ResponseEntity<StartLeaveResponse> startLeave(
            @RequestBody StartLeaveRequest body,
            @RequestHeader(value = "X-Actor-Id", required = false) String actorId,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @RequestHeader(value = "X-Correlation-Id", required = false) String correlationId) {

        AdminController.required(body.employeeId(), "employeeId");
        if (body.expectedChildDate() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "expectedChildDate is required");
        }
        ParentalLeaveRequest request = new ParentalLeaveRequest(
                body.employeeId(),
                body.message() != null ? body.message() : "",
                body.expectedChildDate(),
                body.preferredStartDate() != null
                        ? body.preferredStartDate()
                        : body.expectedChildDate().minusMonths(1),
                Boolean.TRUE.equals(body.split()));

        LeaveRuntime.RunningFlow started = runtime.start(
                request,
                actorId != null ? actorId : body.employeeId(),
                List.of("hr:read:profile"),
                tenantId != null ? tenantId : "default",
                correlationId != null ? correlationId : "corr-" + body.employeeId());

        return ResponseEntity.ok(new StartLeaveResponse(
                started.flowId,
                "CASE-" + body.employeeId(),
                started.status,
                "/api/leave/requests/" + started.flowId + "/approve"));
    }

    public record FlowStatusResponse(String flowId,
                                     String status,
                                     String currentNodeName,
                                     String approvalGateState,
                                     LeaveCase draft,
                                     String failureMessage) {}

    @GetMapping("/requests/{flowId}")
    @Operation(summary = "Flow status + draft case",
               description = "Returns current node, approval-gate state, and the draft "
                       + "LeaveCase produced by the model (null until the model finishes).")
    public ResponseEntity<FlowStatusResponse> status(@PathVariable String flowId) {
        LeaveRuntime.RunningFlow running = runtime.get(flowId);
        if (running == null) return ResponseEntity.notFound().build();

        var currentNode = running.flow.flow().getCurrentNode();
        ApprovalGateNode.State gateState =
                running.flow.approvalGate().getState();

        return ResponseEntity.ok(new FlowStatusResponse(
                flowId,
                running.status,
                currentNode != null ? currentNode.getName() : null,
                gateState != null ? gateState.name() : null,
                runtime.draftFor(flowId),
                running.failureMessage));
    }

    public record ApprovalRequest(String approver, String reason) {}

    @PostMapping("/requests/{flowId}/approve")
    @Operation(summary = "HR specialist approves the draft case",
               description = "Unblocks ApprovalGateNode; downstream fulfilment "
                       + "(payroll task, HRIS update, notification) runs immediately.")
    public ResponseEntity<Map<String, Object>> approve(
            @PathVariable String flowId,
            @RequestBody(required = false) ApprovalRequest body) {
        String approver = body != null && body.approver() != null
                ? body.approver() : "hr-specialist";
        boolean ok = runtime.approve(flowId, approver);
        if (!ok) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of(
                "flowId", flowId,
                "decision", "approved",
                "approver", approver));
    }

    @PostMapping("/requests/{flowId}/reject")
    @Operation(summary = "HR specialist rejects the draft case",
               description = "Routes to NotifyRejection; no payroll or HRIS writes occur.")
    public ResponseEntity<Map<String, Object>> reject(
            @PathVariable String flowId,
            @RequestBody(required = false) ApprovalRequest body) {
        String approver = body != null && body.approver() != null
                ? body.approver() : "hr-specialist";
        String reason = body != null && body.reason() != null
                ? body.reason() : "insufficient documentation";
        boolean ok = runtime.reject(flowId, approver, reason);
        if (!ok) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(Map.of(
                "flowId", flowId,
                "decision", "rejected",
                "approver", approver,
                "reason", reason));
    }

    /* ------------------------------------------------------------------ */
    /*  Audit timeline                                                     */
    /* ------------------------------------------------------------------ */

    @GetMapping("/requests/{flowId}/audit")
    @Operation(summary = "Audit timeline for a flow",
               description = "Returns every AuditEvent emitted during this flow, in order. "
                       + "Includes LLM prompt/response hashes, tool calls, approval decision, "
                       + "guardrail rewrites/blocks, and idempotent-record markers.")
    public ResponseEntity<List<Map<String, Object>>> auditFor(
            @PathVariable String flowId) {
        List<AuditEvent> events = audit.eventsFor(flowId);
        if (events.isEmpty() && runtime.get(flowId) == null) {
            return ResponseEntity.notFound().build();
        }
        List<Map<String, Object>> rendered = events.stream()
                .map(this::renderEvent)
                .collect(Collectors.toList());
        return ResponseEntity.ok(rendered);
    }

    private Map<String, Object> renderEvent(AuditEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("timestamp", e.timestamp().toString());
        m.put("type", e.type());
        m.put("node", e.nodeName());
        if (e.actorId() != null) m.put("actor", e.actorId());
        if (e.tenantId() != null) m.put("tenant", e.tenantId());
        if (e.correlationId() != null) m.put("correlationId", e.correlationId());
        if (e.caseId() != null) m.put("caseId", e.caseId());
        if (!e.payload().isEmpty()) m.put("payload", e.payload());
        return m;
    }

    /* ------------------------------------------------------------------ */
    /*  System introspection                                               */
    /* ------------------------------------------------------------------ */

    public record SystemsSnapshot(int payrollTasks,
                                  int hrisUpdates,
                                  int notifications,
                                  Map<String, Integer> writeCounts) {}

    @GetMapping("/systems")
    @Operation(summary = "Payroll, HRIS and notification totals",
               description = "Payroll tasks and HRIS updates in force, notifications sent, and "
                       + "how many times each downstream system was called.")
    public SystemsSnapshot systems() {
        LeaveSystems s = runtime.systems();
        return new SystemsSnapshot(
                s.payrollTasks().size(),
                s.hrisUpdates().size(),
                s.notifications().size(),
                Map.of(
                        "createPayrollTask", s.writeCount("createPayrollTask"),
                        "cancelPayrollTask", s.writeCount("cancelPayrollTask"),
                        "updateHrisLeave", s.writeCount("updateHrisLeave"),
                        "revertHrisLeave", s.writeCount("revertHrisLeave"),
                        "sendNotification", s.writeCount("sendNotification")));
    }
}
