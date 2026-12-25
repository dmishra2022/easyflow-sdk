package com.easyflow.examples.leave.nodes;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;

/**
 * Reject path: tell the employee the request needs further review and
 * leave the HR specialist's rejection reason on the record. No payroll
 * or HRIS writes happen on this branch.
 */
public final class NotifyRejectionNode extends Node<LeaveCase, Void> {

    private final LeaveSystems systems;

    public NotifyRejectionNode(LeaveSystems systems) {
        super(1, 0);
        this.systems = systems;
        setName("NotifyRejection");
    }

    @Override
    public LeaveCase prep(FlowContext<?> shared) {
        return (LeaveCase) shared.getAttribute(CreateHrCaseDraftTool.DRAFT_CASE);
    }

    @Override
    public Void exec(LeaveCase leaveCase) {
        if (leaveCase != null) {
            systems.sendNotification(
                    leaveCase.employeeId(),
                    "email",
                    "LEAVE_REJECTED",
                    "Your parental-leave request needs further review; "
                            + "an HR specialist will contact you.");
        }
        return null;
    }

    @Override
    public String post(FlowContext<?> shared, LeaveCase leaveCase, Void unused) {
        return "default";
    }
}
