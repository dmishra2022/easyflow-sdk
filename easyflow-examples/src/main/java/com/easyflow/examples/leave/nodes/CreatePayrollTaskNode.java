package com.easyflow.examples.leave.nodes;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.LeaveTypes.PayrollTask;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;

/**
 * Deterministic fulfilment step: creates the payroll task for the
 * approved leave case. Pure Java, no model, intentionally minimal.
 *
 * <p>Writes the created {@link PayrollTask} back to the shared context
 * under {@link #PAYROLL_TASK} so a compensation registered by the
 * flow builder can look it up and roll it back on later failures.</p>
 */
public final class CreatePayrollTaskNode extends Node<LeaveCase, PayrollTask> {

    /** Attribute slot carrying the created {@link PayrollTask}. */
    public static final String PAYROLL_TASK = "leave.payrollTask";

    private final LeaveSystems systems;

    public CreatePayrollTaskNode(LeaveSystems systems) {
        super(1, 0);
        this.systems = systems;
        setName("CreatePayrollTask");
    }

    @Override
    public LeaveCase prep(FlowContext<?> shared) {
        return (LeaveCase) shared.getAttribute(CreateHrCaseDraftTool.DRAFT_CASE);
    }

    @Override
    public PayrollTask exec(LeaveCase leaveCase) {
        if (leaveCase == null) {
            throw new IllegalStateException(
                    "CreatePayrollTaskNode: no draft case on the shared context");
        }
        String idempotencyKey = "payroll:" + leaveCase.caseId();
        return systems.createPayrollTask(idempotencyKey, leaveCase);
    }

    @Override
    public String post(FlowContext<?> shared, LeaveCase leaveCase, PayrollTask task) {
        if (shared != null && task != null) {
            shared.setAttribute(PAYROLL_TASK, task);
        }
        return "default";
    }
}
