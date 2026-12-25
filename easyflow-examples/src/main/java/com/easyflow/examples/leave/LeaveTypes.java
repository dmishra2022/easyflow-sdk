package com.easyflow.examples.leave;

import java.io.Serializable;
import java.time.LocalDate;

/**
 * Small, immutable value types used by the parental-leave reference flow.
 *
 * <p>Grouped here (rather than one file per record) because they are
 * trivial carriers: no behaviour, no mutation, no reflection. Every type
 * is {@link Serializable} so that it survives a checkpoint-and-resume
 * cycle at the approval gate without extra glue.</p>
 */
public final class LeaveTypes {

    private LeaveTypes() {}

    /**
     * The user-visible request as it arrives from the Employee Center.
     *
     * <p>Fields are <em>as reported by the employee</em> and are therefore
     * treated as untrusted content when they land on the
     * {@link com.easyflow.core.FlowContext}. The {@code originalMessage}
     * field in particular is free-text and is marked untrusted so that
     * trusted-only tools cannot be tricked into forwarding attacker
     * content into write APIs.</p>
     */
    public record ParentalLeaveRequest(
            String employeeId,
            String originalMessage,
            LocalDate expectedChildDate,
            LocalDate preferredStartDate,
            boolean split
    ) implements Serializable {}

    /**
     * Minimal employee profile — only the fields the leave flow actually
     * needs, as stored in the HRIS ({@code leave_employee}).
     */
    public record EmployeeProfile(
            String employeeId,
            String country,
            String employmentType,
            int tenureYears,
            String managerId,
            String preferredLocale
    ) implements Serializable {}

    /**
     * Deterministic eligibility calculation. Produced by the
     * {@code calculate_eligibility} tool, which is a pure Java function
     * (no model), so the result is auditable and testable in isolation.
     */
    public record EligibilityResult(
            boolean eligible,
            int entitlementWeeks,
            LocalDate earliestStart,
            LocalDate latestStart,
            String reason
    ) implements Serializable {}

    /**
     * Draft case produced by the model (via {@code create_hr_case}) and
     * handed off to the human-approval gate. {@code policyCitation} is a
     * free-form reference to the policy article id so the HR specialist
     * can double-check the source without re-reading the model's
     * narrative.
     */
    public record LeaveCase(
            String caseId,
            String employeeId,
            String country,
            LocalDate startDate,
            LocalDate endDate,
            String policyCitation,
            String summary
    ) implements Serializable {}

    /**
     * Country policy entry served by the {@code search_leave_policy}
     * tool, stored in {@code leave_policy} and managed through the admin
     * API.
     */
    public record PolicyEntry(
            String id,
            String country,
            String employmentType,
            int entitlementWeeks,
            String bodyText
    ) implements Serializable {}

    /**
     * Payroll task created after approval. {@link LeaveSystems} stores one
     * per idempotency key, which gives exactly-once semantics across
     * replays.
     */
    public record PayrollTask(
            String taskId,
            String caseId,
            String employeeId,
            LocalDate startDate,
            LocalDate endDate
    ) implements Serializable {}

    /**
     * Record of an HRIS leave update. Deliberately separate from the
     * payroll task so that compensation on failure can roll back one
     * without the other.
     */
    public record HrisLeaveUpdate(
            String updateId,
            String caseId,
            String employeeId,
            LocalDate startDate,
            LocalDate endDate,
            String status
    ) implements Serializable {}

    /**
     * Notification sent to the employee or manager at various stages
     * (draft received, approved, rejected, pre-leave reminder).
     */
    public record Notification(
            String recipient,
            String channel,
            String kind,
            String body
    ) implements Serializable {}
}
