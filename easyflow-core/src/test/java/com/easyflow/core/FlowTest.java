package com.easyflow.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlowTest {

    private static class TestNode extends Node<String, Integer> {
        @Override
        public String prep(FlowContext<?> shared) {
            return (String) shared.getAttribute("input");
        }

        @Override
        public Integer exec(String input) throws Exception {
            return input.length();
        }

        @Override
        public String post(FlowContext<?> shared, String prepRes, Integer execRes) {
            shared.setAttribute("result", execRes);
            return execRes > 0 ? "success" : "empty";
        }
    }

    @Test
    @DisplayName("Flow orchestrates a simple node chain")
    void testFlowChain() throws Exception {
        TestNode nodeA = new TestNode();
        TestNode nodeB = new TestNode();

        nodeA.next(nodeB, "success");

        Flow flow = new Flow(nodeA);
        FlowContext<Object> shared = new FlowContext<>(null);
        shared.setAttribute("input", "hello");

        String result = flow.run(shared);

        assertEquals("success", result);
        assertEquals(5, (Integer) shared.getAttribute("result"));
    }

    @Test
    @DisplayName("Flow with no successors returns last action")
    void testSingleNodeFlow() throws Exception {
        TestNode nodeA = new TestNode();

        Flow flow = new Flow(nodeA);
        FlowContext<Object> shared = new FlowContext<>(null);
        shared.setAttribute("input", "flow");

        String result = flow.run(shared);

        assertEquals("success", result);
        assertEquals(4, (Integer) shared.getAttribute("result"));
    }
}
