package com.easyflow.examples.leave.nodes;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.HrisLeaveUpdate;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;

/**
 * Deterministic fulfilment step: records the approved leave in the HRIS.
 *
 * <p>Separate from {@link CreatePayrollTaskNode} so that compensations
 * can roll back one without the other — the two systems commonly fail
 * independently and the design doc explicitly asks for "idempotent
 * actions and compensating steps".</p>
 */
public final class UpdateHrisLeaveNode extends Node<LeaveCase, HrisLeaveUpdate> {

    /** Attribute slot carrying the created {@link HrisLeaveUpdate}. */
    public static final String HRIS_UPDATE = "leave.hrisUpdate";

    private final LeaveSystems systems;

    public UpdateHrisLeaveNode(LeaveSystems systems) {
        super(1, 0);
        this.systems = systems;
        setName("UpdateHrisLeave");
    }

    @Override
    public LeaveCase prep(FlowContext<?> shared) {
        return (LeaveCase) shared.getAttribute(CreateHrCaseDraftTool.DRAFT_CASE);
    }

    @Override
    public HrisLeaveUpdate exec(LeaveCase leaveCase) {
        if (leaveCase == null) {
            throw new IllegalStateException(
                    "UpdateHrisLeaveNode: no draft case on the shared context");
        }
        String idempotencyKey = "hris:" + leaveCase.caseId();
        return systems.updateHrisLeave(idempotencyKey, leaveCase);
    }

    @Override
    public String post(FlowContext<?> shared, LeaveCase leaveCase, HrisLeaveUpdate update) {
        if (shared != null && update != null) {
            shared.setAttribute(HRIS_UPDATE, update);
        }
        return "default";
    }
}
