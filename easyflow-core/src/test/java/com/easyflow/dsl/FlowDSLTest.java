package com.easyflow.dsl;

import com.easyflow.core.Flow;
import com.easyflow.core.Node;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FlowDSLTest {

    private static class TestNode extends Node<String, String> {
        @Override
        public String prep(com.easyflow.core.FlowContext<?> shared) {
            return "input";
        }
        @Override
        public String exec(String input) throws Exception {
            return input + "-done";
        }
        @Override
        public String post(com.easyflow.core.FlowContext<?> shared, String prepRes, String execRes) {
            return "next";
        }
    }

    @Test
    void testBuildSimpleFlow() {
        TestNode nodeA = new TestNode();
        TestNode nodeB = new TestNode();

        Flow flow = FlowDSL.flow()
            .start(nodeA)
            .then(nodeB, "next")
            .build();

        assertNotNull(flow);
        assertEquals(nodeA, new FlowAccessor(flow).getStartNode());
    }

    @Test
    void testBuildFlowWithDefaultAction() {
        TestNode nodeA = new TestNode();
        TestNode nodeB = new TestNode();

        Flow flow = FlowDSL.flow()
            .start(nodeA)
            .then(nodeB)
            .build();

        assertNotNull(flow);
    }

    @Test
    void testBuildWithoutStartNodeThrows() {
        assertThrows(IllegalStateException.class, () -> {
            FlowDSL.flow().build();
        });
    }

    @Test
    void testThenWithoutStartNodeThrows() {
        assertThrows(IllegalStateException.class, () -> {
            FlowDSL.flow().then(new TestNode());
        });
    }

    @Test
    void testChainMultipleNodes() {
        TestNode nodeA = new TestNode();
        TestNode nodeB = new TestNode();
        TestNode nodeC = new TestNode();

        Flow flow = FlowDSL.flow()
            .start(nodeA)
            .then(nodeB, "next")
            .then(nodeC, "next")
            .build();

        assertNotNull(flow);
    }

    /**
     * Accessor to read the protected startNode field for testing.
     */
    private static class FlowAccessor {
        private final Flow flow;

        FlowAccessor(Flow flow) {
            this.flow = flow;
        }

        Node<?, ?> getStartNode() {
            return flowStartNode(flow);
        }

        private Node<?, ?> flowStartNode(Flow f) {
            try {
                java.lang.reflect.Field field = Flow.class.getDeclaredField("startNode");
                field.setAccessible(true);
                return (Node<?, ?>) field.get(f);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }
}
