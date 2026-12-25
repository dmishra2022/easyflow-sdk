package com.easyflow.persistence;

import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlowCheckpointTest {

    @Test
    void testCreationAndGetters() {
        FlowState state = new FlowState("flow-1", "node-a", "next", null, null);
        FlowCheckpoint cp = new FlowCheckpoint("cp-1", "flow-1", state);

        assertEquals("cp-1", cp.getCheckpointId());
        assertEquals("flow-1", cp.getFlowId());
        assertEquals(state, cp.getState());
        assertTrue(cp.getCreatedAt() > 0);
    }

    @Test
    void testSetters() {
        FlowCheckpoint cp = new FlowCheckpoint();
        cp.setCheckpointId("cp-2");
        cp.setFlowId("flow-2");

        FlowState state = new FlowState("flow-2", "node-b", "approved", null, null);
        cp.setState(state);
        cp.setCreatedAt(12345L);

        assertEquals("cp-2", cp.getCheckpointId());
        assertEquals("flow-2", cp.getFlowId());
        assertEquals(state, cp.getState());
        assertEquals(12345L, cp.getCreatedAt());
    }
}
