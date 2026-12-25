package com.easyflow.autonomy;

import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Confirms {@link AutonomyApprovals} typed approvals interoperate with
 * the legacy raw {@code easyflow.autonomy.approved.*} attribute pattern.
 */
class AutonomyApprovalsTest {

    @Test
    void grantedToolIsReportedGranted() {
        FlowContext<Object> shared = new FlowContext<>(null);
        AutonomyApprovals.grant(shared, "delete");
        assertTrue(AutonomyApprovals.isGranted(shared, "delete"));
    }

    @Test
    void notGrantedIsFalse() {
        FlowContext<Object> shared = new FlowContext<>(null);
        assertFalse(AutonomyApprovals.isGranted(shared, "delete"));
    }

    @Test
    void revokeClearsGrant() {
        FlowContext<Object> shared = new FlowContext<>(null);
        AutonomyApprovals.grant(shared, "delete");
        AutonomyApprovals.revoke(shared, "delete");
        assertFalse(AutonomyApprovals.isGranted(shared, "delete"));
    }

    @Test
    void legacyRawAttributeIsHonoured() {
        FlowContext<Object> shared = new FlowContext<>(null);
        // Simulate code that grew up before AutonomyApprovals existed.
        shared.setAttribute("easyflow.autonomy.approved.delete", Boolean.TRUE);
        assertTrue(AutonomyApprovals.isGranted(shared, "delete"));
    }

    @Test
    void blankToolNameIsRejected() {
        FlowContext<Object> shared = new FlowContext<>(null);
        assertThrows(IllegalArgumentException.class,
                () -> AutonomyApprovals.grant(shared, " "));
    }

    @Test
    void nullSharedIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> AutonomyApprovals.grant(null, "delete"));
    }

    @Test
    void isGrantedToleratesNullInputs() {
        assertFalse(AutonomyApprovals.isGranted(null, "x"));
        assertFalse(AutonomyApprovals.isGranted(new FlowContext<>(null), null));
    }
}
