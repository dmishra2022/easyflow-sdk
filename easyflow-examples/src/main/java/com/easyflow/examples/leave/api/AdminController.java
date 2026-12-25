package com.easyflow.examples.leave.api;

import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.examples.leave.LeaveTypes.PolicyEntry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Records and operations endpoints for the parental-leave API.
 *
 * <h2>Endpoints</h2>
 * <ul>
 *   <li>{@code GET/POST /api/leave/admin/policies}, {@code DELETE /api/leave/admin/policies/{id}}:
 *       the governed policy knowledge base.</li>
 *   <li>{@code GET /api/leave/admin/employees}: employees in the HRIS table.
 *       Create them with {@code POST /api/leave/employees}.</li>
 *   <li>{@code GET /api/leave/admin/state}: counts of records and downstream calls.</li>
 *   <li>{@code POST /api/leave/admin/reset}: delete employees, their writes,
 *       notifications, the call log and the audit timeline. Policies are kept.</li>
 *   <li>{@code POST /api/leave/admin/simulate/payroll-outage} and
 *       {@code .../hris-outage}: make the next call to that system fail, to
 *       exercise retries and the saga compensation.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/leave/admin")
@Tag(name = "Admin", description = "Policy and employee records, reset, and outage switches.")
public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    private final LeaveRuntime runtime;
    private final JdbcAuditSink audit;

    public AdminController(LeaveRuntime runtime, JdbcAuditSink audit) {
        this.runtime = runtime;
        this.audit = audit;
    }

    public record PolicyRequest(String id, String country, String employmentType,
                                Integer entitlementWeeks, String bodyText) {}

    public record ResetResponse(int flowsCancelled, int employeesCleared, int auditEventsCleared,
                                boolean failInjectorsCleared) {}

    public record OutageResponse(String kind, boolean on, String note) {}

    @GetMapping("/policies")
    @Operation(summary = "List governed policies")
    public List<PolicyEntry> policies() {
        return runtime.systems().allPolicies();
    }

    @PostMapping("/policies")
    @Operation(summary = "Create or replace a policy",
               description = "The search_leave_policy tool and the eligibility calculation read these.")
    public PolicyEntry upsertPolicy(@RequestBody PolicyRequest req) {
        String id = required(req.id(), "id");
        String country = required(req.country(), "country").toUpperCase();
        String type = required(req.employmentType(), "employmentType").toUpperCase();
        String body = required(req.bodyText(), "bodyText");
        if (req.entitlementWeeks() == null || req.entitlementWeeks() <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "entitlementWeeks must be a positive number");
        }
        PolicyEntry entry = new PolicyEntry(id, country, type, req.entitlementWeeks(), body);
        runtime.systems().addPolicy(entry);
        return entry;
    }

    @DeleteMapping("/policies/{id}")
    @Operation(summary = "Delete a policy")
    public ResponseEntity<Void> deletePolicy(@PathVariable String id) {
        return runtime.systems().removePolicy(id)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @GetMapping("/employees")
    @Operation(summary = "List employees in the HRIS table")
    public List<EmployeeProfile> employees() {
        return runtime.systems().employees();
    }

    @GetMapping("/state")
    @Operation(summary = "Record and call counts",
               description = "Employees, policies, tracked flows, and how many times each downstream "
                       + "system was called, including compensations.")
    public Map<String, Object> state() {
        LeaveSystems s = runtime.systems();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("employees", s.employeeIds());
        m.put("policyEntries", s.allPolicies().size());
        m.put("inFlightFlows", runtime.all().size());
        m.put("payrollWrites", s.writeCount("createPayrollTask"));
        m.put("payrollCompensations", s.writeCount("cancelPayrollTask"));
        m.put("hrisWrites", s.writeCount("updateHrisLeave"));
        m.put("hrisCompensations", s.writeCount("revertHrisLeave"));
        m.put("notifications", s.writeCount("sendNotification"));
        return m;
    }

    @PostMapping("/reset")
    @Operation(summary = "Delete employees, writes, notifications and audit events",
               description = "Policies are kept. In-flight flows are forgotten.")
    public ResetResponse reset() {
        int employeesBefore = runtime.systems().employeeIds().size();
        int flows = runtime.clearAll();
        runtime.systems().clearFixtures();
        int events = audit.clear();
        log.info("admin/reset: {} flows forgotten, {} employees and {} audit events deleted",
                flows, employeesBefore, events);
        return new ResetResponse(flows, employeesBefore, events, true);
    }

    @PostMapping("/simulate/payroll-outage")
    @Operation(summary = "Toggle a payroll outage",
               description = "When on=true, the next createPayrollTask throws. Combined with "
                       + "IdempotentNode's compensation this exercises the saga from the payroll side.")
    public OutageResponse payrollOutage(@RequestParam(defaultValue = "true") boolean on) {
        runtime.systems().failPayrollOnNextCall(on);
        return new OutageResponse("payroll", on,
                on ? "Next createPayrollTask will throw. HRIS write will not be reached."
                   : "Payroll outage cleared.");
    }

    @PostMapping("/simulate/hris-outage")
    @Operation(summary = "Toggle an HRIS outage",
               description = "When on=true, the next updateHrisLeave throws. Because HRIS is the "
                       + "second write, the registered compensation cancels the payroll task.")
    public OutageResponse hrisOutage(@RequestParam(defaultValue = "true") boolean on) {
        runtime.systems().failHrisOnNextCall(on);
        return new OutageResponse("hris", on,
                on ? "Payroll will succeed, HRIS will fail, compensation on payroll will fire."
                   : "HRIS outage cleared.");
    }

    static String required(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is required");
        }
        return value.trim();
    }
}
