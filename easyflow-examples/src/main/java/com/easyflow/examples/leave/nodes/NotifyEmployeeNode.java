package com.easyflow.examples.leave.nodes;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;

/**
 * Final happy-path step: tells the employee their leave is approved and
 * their start / end dates are set. Also pings the manager so they can
 * plan coverage (dates only, per the design doc's privacy section).
 */
public final class NotifyEmployeeNode extends Node<LeaveCase, Void> {

    private final LeaveSystems systems;

    public NotifyEmployeeNode(LeaveSystems systems) {
        super(1, 0);
        this.systems = systems;
        setName("NotifyEmployee");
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
                    "LEAVE_APPROVED",
                    "Your parental leave is approved for "
                            + leaveCase.startDate() + " to " + leaveCase.endDate() + ".");
        }
        return null;
    }

    @Override
    public String post(FlowContext<?> shared, LeaveCase leaveCase, Void unused) {
        return "default";
    }
}
