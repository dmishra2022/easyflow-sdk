package com.easyflow.control;

import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApprovalGateNodeTest {

    @Test
    void testApproveUnblocksExec() throws Exception {
        ApprovalGateNode gate = new ApprovalGateNode();

        Thread t = new Thread(() -> {
            try {
                String result = gate.exec(null);
                assertEquals("approved", result);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        t.start();

        Thread.sleep(100);
        gate.approve("user1");
        t.join(5000);

        assertTrue(t.getState() == Thread.State.TERMINATED, "Thread should have finished");
        assertEquals(ApprovalGateNode.State.APPROVED, gate.getState());
        assertEquals("user1", gate.getApprover());
    }

    @Test
    void testRejectUnblocksExec() throws Exception {
        ApprovalGateNode gate = new ApprovalGateNode();

        Thread t = new Thread(() -> {
            try {
                String result = gate.exec(null);
                assertEquals("rejected", result);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        t.start();

        Thread.sleep(100);
        gate.reject("user2", "not allowed");
        t.join(5000);

        assertTrue(t.getState() == Thread.State.TERMINATED, "Thread should have finished");
        assertEquals(ApprovalGateNode.State.REJECTED, gate.getState());
        assertEquals("user2", gate.getApprover());
        assertEquals("not allowed", gate.getReason());
    }

    @Test
    void testPostReturnsDecision() {
        ApprovalGateNode gate = new ApprovalGateNode();

        String result = gate.post(new FlowContext<>(null), null, "approved");
        assertEquals("approved", result);

        result = gate.post(new FlowContext<>(null), null, "rejected");
        assertEquals("rejected", result);
    }

    @Test
    void testInitialStateIsPending() {
        ApprovalGateNode gate = new ApprovalGateNode();
        assertEquals(ApprovalGateNode.State.PENDING, gate.getState());
    }

    @Test
    void testApproveAfterRejectIsNoOp() throws Exception {
        ApprovalGateNode gate = new ApprovalGateNode();
        gate.reject("user2", "no");

        gate.approve("user1");
        assertEquals(ApprovalGateNode.State.REJECTED, gate.getState());
        assertEquals("user2", gate.getApprover());
    }
}
