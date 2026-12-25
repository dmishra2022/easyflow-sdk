package com.easyflow.persistence;

import com.easyflow.core.FlowContext;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlowStateTest {

    @Test
    void testCreationAndGetters() {
        FlowContext<Object> shared = new FlowContext<>("payload");
        shared.setAttribute("key", "value");

        FlowState state = new FlowState(
                "flow-1", "node-a", "next", shared,
                java.util.List.of("node-a")
        );

        assertEquals("flow-1", state.getFlowId());
        assertEquals("node-a", state.getCurrentNodeName());
        assertEquals("next", state.getLastAction());
        assertEquals(shared, state.getSharedContext());
        assertEquals(java.util.List.of("node-a"), state.getExecutionHistory());
        assertTrue(state.getStartedAt() > 0);
        assertTrue(state.getUpdatedAt() > 0);
    }

    @Test
    void testAddExecutionStep() {
        FlowState state = new FlowState("flow-1", null, null, null, null);
        state.addExecutionStep("node-a");
        state.addExecutionStep("node-b");

        assertEquals(2, state.getExecutionHistory().size());
        assertTrue(state.getExecutionHistory().contains("node-a"));
        assertTrue(state.getExecutionHistory().contains("node-b"));
    }

    @Test
    void testSetters() {
        FlowState state = new FlowState();
        state.setFlowId("flow-2");
        state.setCurrentNodeName("node-x");
        state.setLastAction("approved");

        assertEquals("flow-2", state.getFlowId());
        assertEquals("node-x", state.getCurrentNodeName());
        assertEquals("approved", state.getLastAction());
    }
}
