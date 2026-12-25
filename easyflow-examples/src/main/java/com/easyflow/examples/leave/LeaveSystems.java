package com.easyflow.examples.leave;

import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.examples.leave.LeaveTypes.HrisLeaveUpdate;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.LeaveTypes.Notification;
import com.easyflow.examples.leave.LeaveTypes.PayrollTask;
import com.easyflow.examples.leave.LeaveTypes.PolicyEntry;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Date;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The systems the parental-leave agent talks to: HRIS, policy knowledge
 * base, payroll and the notification bus, stored in the tables from
 * {@code leave-schema.sql}.
 *
 * <p>Every call into a downstream system is recorded in
 * {@code leave_system_call}, so {@link #writeCount(String)} reflects what
 * actually happened, including retries and compensations.</p>
 *
 * <p>This class is deliberately <strong>not</strong> stored on the
 * {@link com.easyflow.core.FlowContext}: it would not survive
 * serialization at the approval gate. Each tool and fulfilment node
 * receives it through its constructor instead.</p>
 */
public final class LeaveSystems {

    private static final RowMapper<EmployeeProfile> EMPLOYEE = (rs, i) -> new EmployeeProfile(
            rs.getString("employee_id"), rs.getString("country"), rs.getString("employment_type"),
            rs.getInt("tenure_years"), rs.getString("manager_id"), rs.getString("preferred_locale"));
    private static final RowMapper<PolicyEntry> POLICY = (rs, i) -> new PolicyEntry(
            rs.getString("id"), rs.getString("country"), rs.getString("employment_type"),
            rs.getInt("entitlement_weeks"), rs.getString("body_text"));
    private static final RowMapper<PayrollTask> PAYROLL = (rs, i) -> new PayrollTask(
            rs.getString("task_id"), rs.getString("case_id"), rs.getString("employee_id"),
            rs.getDate("start_date").toLocalDate(), rs.getDate("end_date").toLocalDate());
    private static final RowMapper<HrisLeaveUpdate> HRIS = (rs, i) -> new HrisLeaveUpdate(
            rs.getString("update_id"), rs.getString("case_id"), rs.getString("employee_id"),
            rs.getDate("start_date").toLocalDate(), rs.getDate("end_date").toLocalDate(), rs.getString("status"));
    private static final RowMapper<Notification> NOTIFICATION = (rs, i) -> new Notification(
            rs.getString("recipient"), rs.getString("channel"), rs.getString("kind"), rs.getString("body"));

    private final JdbcTemplate jdbc;

    /** Outage switches for the admin chaos endpoints; they make the next real call fail. */
    private volatile boolean failPayroll = false;
    private volatile boolean failHris = false;

    public LeaveSystems(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /* ------------------------------------------------------------------ */
    /*  Records                                                            */
    /* ------------------------------------------------------------------ */

    /** Create or replace an employee profile. */
    public LeaveSystems withEmployee(EmployeeProfile p) {
        int updated = jdbc.update("""
                UPDATE leave_employee SET country = ?, employment_type = ?, tenure_years = ?,
                    manager_id = ?, preferred_locale = ? WHERE employee_id = ?""",
                p.country(), p.employmentType(), p.tenureYears(), p.managerId(), p.preferredLocale(), p.employeeId());
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO leave_employee (employee_id, country, employment_type, tenure_years,
                        manager_id, preferred_locale, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)""",
                    p.employeeId(), p.country(), p.employmentType(), p.tenureYears(), p.managerId(),
                    p.preferredLocale(), now());
        }
        return this;
    }

    /** Create or replace a policy entry. */
    public LeaveSystems addPolicy(PolicyEntry e) {
        int updated = jdbc.update("""
                UPDATE leave_policy SET country = ?, employment_type = ?, entitlement_weeks = ?, body_text = ?
                WHERE id = ?""", e.country(), e.employmentType(), e.entitlementWeeks(), e.bodyText(), e.id());
        if (updated == 0) {
            jdbc.update("""
                    INSERT INTO leave_policy (id, country, employment_type, entitlement_weeks, body_text, created_at)
                    VALUES (?, ?, ?, ?, ?, ?)""",
                    e.id(), e.country(), e.employmentType(), e.entitlementWeeks(), e.bodyText(), now());
        }
        return this;
    }

    public boolean removePolicy(String id) {
        return jdbc.update("DELETE FROM leave_policy WHERE id = ?", id) > 0;
    }

    public LeaveSystems failPayrollOnNextCall(boolean fail) {
        this.failPayroll = fail;
        return this;
    }

    public LeaveSystems failHrisOnNextCall(boolean fail) {
        this.failHris = fail;
        return this;
    }

    /**
     * Delete employees (and, through the foreign keys, their payroll and
     * HRIS rows), notifications and the call log, and switch off the
     * outage switches. Policies are kept.
     */
    public void clearFixtures() {
        jdbc.update("DELETE FROM leave_notification");
        jdbc.update("DELETE FROM leave_system_call");
        jdbc.update("DELETE FROM leave_hris_update");
        jdbc.update("DELETE FROM leave_payroll_task");
        jdbc.update("DELETE FROM leave_employee");
        failPayroll = false;
        failHris = false;
    }

    public List<String> employeeIds() {
        return jdbc.queryForList("SELECT employee_id FROM leave_employee ORDER BY employee_id", String.class);
    }

    public List<EmployeeProfile> employees() {
        return jdbc.query("SELECT * FROM leave_employee ORDER BY employee_id", EMPLOYEE);
    }

    public List<PolicyEntry> allPolicies() {
        return jdbc.query("SELECT * FROM leave_policy ORDER BY country, employment_type, id", POLICY);
    }

    /* ------------------------------------------------------------------ */
    /*  Reads (safe)                                                       */
    /* ------------------------------------------------------------------ */

    public EmployeeProfile getEmployee(String employeeId) {
        List<EmployeeProfile> found = jdbc.query("SELECT * FROM leave_employee WHERE employee_id = ?", EMPLOYEE, employeeId);
        return found.isEmpty() ? null : found.get(0);
    }

    public List<PolicyEntry> searchPolicies(String country, String employmentType) {
        if (employmentType == null) {
            return jdbc.query("SELECT * FROM leave_policy WHERE country = ? ORDER BY id", POLICY, country);
        }
        return jdbc.query("SELECT * FROM leave_policy WHERE country = ? AND employment_type = ? ORDER BY id",
                POLICY, country, employmentType);
    }

    /* ------------------------------------------------------------------ */
    /*  Writes (idempotent: key -> stored result)                          */
    /* ------------------------------------------------------------------ */

    /**
     * Create a payroll task, keyed by {@code idempotencyKey}. A repeat
     * call with the same key returns the stored task, which is what makes
     * the {@link com.easyflow.idempotency.IdempotentNode} wrapper
     * meaningful.
     */
    public PayrollTask createPayrollTask(String idempotencyKey, LeaveCase leaveCase) {
        logCall("createPayrollTask");
        if (failPayroll) throw new IllegalStateException("payroll backend down");
        PayrollTask existing = activePayroll(idempotencyKey);
        if (existing != null) return existing;
        String taskId = "PT-" + UUID.randomUUID();
        try {
            int revived = jdbc.update("""
                    UPDATE leave_payroll_task SET task_id = ?, status = 'ACTIVE', created_at = ?, cancelled_at = NULL
                    WHERE idempotency_key = ? AND status = 'CANCELLED'""", taskId, now(), idempotencyKey);
            if (revived == 0) {
                jdbc.update("""
                        INSERT INTO leave_payroll_task (idempotency_key, task_id, case_id, employee_id,
                            start_date, end_date, status, created_at) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?)""",
                        idempotencyKey, taskId, leaveCase.caseId(), leaveCase.employeeId(),
                        Date.valueOf(leaveCase.startDate()), Date.valueOf(leaveCase.endDate()), now());
            }
        } catch (DuplicateKeyException race) {
            return activePayroll(idempotencyKey);
        }
        return activePayroll(idempotencyKey);
    }

    /** Compensating action for {@link #createPayrollTask(String, LeaveCase)}. */
    public void cancelPayrollTask(String idempotencyKey) {
        int cancelled = jdbc.update("""
                UPDATE leave_payroll_task SET status = 'CANCELLED', cancelled_at = ?
                WHERE idempotency_key = ? AND status = 'ACTIVE'""", now(), idempotencyKey);
        if (cancelled > 0) logCall("cancelPayrollTask");
    }

    public HrisLeaveUpdate updateHrisLeave(String idempotencyKey, LeaveCase leaveCase) {
        logCall("updateHrisLeave");
        if (failHris) throw new IllegalStateException("hris backend down");
        HrisLeaveUpdate existing = approvedHris(idempotencyKey);
        if (existing != null) return existing;
        String updateId = "HR-" + UUID.randomUUID();
        try {
            int revived = jdbc.update("""
                    UPDATE leave_hris_update SET update_id = ?, status = 'APPROVED', created_at = ?, reverted_at = NULL
                    WHERE idempotency_key = ? AND status = 'REVERTED'""", updateId, now(), idempotencyKey);
            if (revived == 0) {
                jdbc.update("""
                        INSERT INTO leave_hris_update (idempotency_key, update_id, case_id, employee_id,
                            start_date, end_date, status, created_at) VALUES (?, ?, ?, ?, ?, ?, 'APPROVED', ?)""",
                        idempotencyKey, updateId, leaveCase.caseId(), leaveCase.employeeId(),
                        Date.valueOf(leaveCase.startDate()), Date.valueOf(leaveCase.endDate()), now());
            }
        } catch (DuplicateKeyException race) {
            return approvedHris(idempotencyKey);
        }
        return approvedHris(idempotencyKey);
    }

    public void revertHrisLeave(String idempotencyKey) {
        int reverted = jdbc.update("""
                UPDATE leave_hris_update SET status = 'REVERTED', reverted_at = ?
                WHERE idempotency_key = ? AND status = 'APPROVED'""", now(), idempotencyKey);
        if (reverted > 0) logCall("revertHrisLeave");
    }

    public void sendNotification(String recipient, String channel, String kind, String body) {
        logCall("sendNotification");
        jdbc.update("""
                INSERT INTO leave_notification (id, recipient, channel, kind, body, created_at)
                VALUES (?, ?, ?, ?, ?, ?)""", UUID.randomUUID().toString(), recipient, channel, kind, body, now());
    }

    /* ------------------------------------------------------------------ */
    /*  Introspection                                                      */
    /* ------------------------------------------------------------------ */

    /** Payroll tasks that are in force (not cancelled by a compensation). */
    public List<PayrollTask> payrollTasks() {
        return jdbc.query("SELECT * FROM leave_payroll_task WHERE status = 'ACTIVE' ORDER BY created_at", PAYROLL);
    }

    /** HRIS leave updates that are in force (not reverted). */
    public List<HrisLeaveUpdate> hrisUpdates() {
        return jdbc.query("SELECT * FROM leave_hris_update WHERE status = 'APPROVED' ORDER BY created_at", HRIS);
    }

    public List<Notification> notifications() {
        return jdbc.query("SELECT * FROM leave_notification ORDER BY created_at", NOTIFICATION);
    }

    public int writeCount(String endpoint) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM leave_system_call WHERE endpoint = ?", Integer.class, endpoint);
        return n == null ? 0 : n;
    }

    private PayrollTask activePayroll(String key) {
        List<PayrollTask> found = jdbc.query(
                "SELECT * FROM leave_payroll_task WHERE idempotency_key = ? AND status = 'ACTIVE'", PAYROLL, key);
        return found.isEmpty() ? null : found.get(0);
    }

    private HrisLeaveUpdate approvedHris(String key) {
        List<HrisLeaveUpdate> found = jdbc.query(
                "SELECT * FROM leave_hris_update WHERE idempotency_key = ? AND status = 'APPROVED'", HRIS, key);
        return found.isEmpty() ? null : found.get(0);
    }

    private void logCall(String endpoint) {
        jdbc.update("INSERT INTO leave_system_call (id, endpoint, called_at) VALUES (?, ?, ?)",
                UUID.randomUUID().toString(), endpoint, now());
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    /* ------------------------------------------------------------------ */
    /*  Eligibility rules (used by the eligibility tool and tests)         */
    /* ------------------------------------------------------------------ */

    /** The authoritative "earliest start" rule used by both the tool and tests. */
    public static LocalDate earliestStartFor(LocalDate expectedChildDate) {
        return expectedChildDate.minusWeeks(6);
    }

    /** The authoritative "latest start" rule used by both the tool and tests. */
    public static LocalDate latestStartFor(LocalDate expectedChildDate) {
        return expectedChildDate.plusWeeks(4);
    }
}
