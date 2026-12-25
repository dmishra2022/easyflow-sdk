package com.easyflow.control;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.persistence.FlowCheckpoint;
import com.easyflow.persistence.FlowState;
import com.easyflow.persistence.InMemoryFlowPersistence;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PausableFlowTest {

    private static class TestNode extends Node<String, String> {
        int execCount = 0;
        @Override
        public String prep(FlowContext<?> shared) {
            return "input";
        }
        @Override
        public String exec(String input) throws Exception {
            execCount++;
            return input + "-processed";
        }
        @Override
        public String post(FlowContext<?> shared, String prepRes, String execRes) {
            return "next";
        }
    }

    @Test
    void testRegisterNodeSetsStart() {
        PausableFlow flow = new PausableFlow("test-flow");
        TestNode node = new TestNode();
        flow.registerNode("first", node);
        assertEquals("test-flow", flow.getFlowId());
    }

    @Test
    void testPauseAndResume() throws Exception {
        PausableFlow flow = new PausableFlow("test-flow");
        TestNode node1 = new TestNode();
        TestNode node2 = new TestNode();
        flow.registerNode("first", node1);
        flow.registerNode("second", node2);
        node1.next(node2, "next");

        // First run - executes node1, then pauses
        flow.pause();
        FlowContext<Object> shared = new FlowContext<>(null);
        shared.setAttribute("key", "value");
        String result = flow.run(shared);

        assertEquals(1, node1.execCount);
        assertEquals(0, node2.execCount);
        assertTrue(flow.isPaused());
        assertEquals("next", result);

        // Save checkpoint
        InMemoryFlowPersistence persistence = new InMemoryFlowPersistence();
        FlowCheckpoint checkpoint = flow.createCheckpoint(persistence);
        assertNotNull(checkpoint.getCheckpointId());
        assertEquals("second", checkpoint.getState().getCurrentNodeName());

        // Resume - should continue from node2
        flow.resume(checkpoint);
        flow.run(shared);

        assertEquals(1, node1.execCount, "node1 should not run again");
        assertEquals(1, node2.execCount, "node2 should run after resume");
    }

    @Test
    void testResumeFromBeginningIfNoNodeName() throws Exception {
        PausableFlow flow = new PausableFlow("test-flow");
        TestNode node = new TestNode();
        flow.registerNode("only", node);

        FlowContext<Object> shared = new FlowContext<>(null);
        flow.run(shared);
        assertEquals(1, node.execCount);

        // Checkpoint with null current node - resume restarts from start
        FlowState state = new FlowState("test-flow", null, null, null, null);
        FlowCheckpoint cp = new FlowCheckpoint("cp", "test-flow", state);
        flow.resume(cp);
        flow.run(shared);
        assertEquals(2, node.execCount);
    }

    @Test
    void testIsPausedFalseWhenNotPaused() throws Exception {
        PausableFlow flow = new PausableFlow("test-flow");
        TestNode node = new TestNode();
        flow.registerNode("only", node);

        FlowContext<Object> shared = new FlowContext<>(null);
        flow.run(shared);

        assertFalse(flow.isPaused());
    }
}
