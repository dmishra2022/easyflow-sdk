package com.easyflow.core;

import com.easyflow.exception.FlowTimeoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NodeTest {

    private static class TestNode extends Node<String, Integer> {
        int execCount = 0;
        boolean shouldFail = false;
        int failUntil = 0;

        TestNode() {
            super();
        }

        TestNode(int maxRetries, long waitDelayMs) {
            super(maxRetries, waitDelayMs);
        }

        TestNode(int maxRetries, long waitDelayMs, long timeoutMs) {
            super(maxRetries, waitDelayMs, timeoutMs);
        }

        @Override
        public String prep(FlowContext<?> shared) {
            return (String) shared.getAttribute("input");
        }

        @Override
        public Integer exec(String input) throws Exception {
            execCount++;
            if (shouldFail && execCount <= failUntil) {
                throw new RuntimeException("Simulated failure");
            }
            return input.length();
        }

        @Override
        public String post(FlowContext<?> shared, String prepRes, Integer execRes) {
            shared.setAttribute("result", execRes);
            return "done";
        }
    }

    @Test
    @DisplayName("Basic prep-exec-post lifecycle")
    void testBasicLifecycle() throws Exception {
        TestNode node = new TestNode();
        FlowContext<Object> shared = new FlowContext<>(null);
        shared.setAttribute("input", "hello");

        String action = node.run(shared);

        assertEquals(1, node.execCount);
        assertEquals(5, (Integer) shared.getAttribute("result"));
        assertEquals("done", action);
    }

    @Test
    @DisplayName("Retry logic - succeeds after retries")
    void testRetryLogic() throws Exception {
        TestNode node = new TestNode(3, 0);
        node.shouldFail = true;
        node.failUntil = 2;

        FlowContext<Object> shared = new FlowContext<>(null);
        shared.setAttribute("input", "test");

        String action = node.run(shared);

        assertEquals(3, node.execCount);
        assertEquals(4, (Integer) shared.getAttribute("result"));
        assertEquals("done", action);
    }

    @Test
    @DisplayName("Timeout support - slow node throws FlowTimeoutException")
    void testTimeout() throws Exception {
        TestNode slowNode = new TestNode(1, 0, 50) {
            @Override
            public Integer exec(String input) throws Exception {
                Thread.sleep(200);
                return input.length();
            }

            @Override
            public String prep(FlowContext<?> shared) {
                return (String) shared.getAttribute("input");
            }

            @Override
            public String post(FlowContext<?> shared, String prepRes, Integer execRes) {
                return "done";
            }
        };

        FlowContext<Object> shared = new FlowContext<>(null);
        shared.setAttribute("input", "hello");

        assertThrows(FlowTimeoutException.class, () -> slowNode.run(shared));
    }

    @Test
    @DisplayName("Successor chaining")
    void testSuccessorChaining() {
        TestNode nodeA = new TestNode();
        TestNode nodeB = new TestNode();

        nodeA.next(nodeB, "done");

        assertTrue(nodeA.getSuccessors().containsKey("done"));
        assertEquals(nodeB, nodeA.getSuccessors().get("done"));
    }

    @Test
    @DisplayName("Default action chaining")
    void testDefaultActionChaining() {
        TestNode nodeA = new TestNode();
        TestNode nodeB = new TestNode();

        nodeA.next(nodeB);

        assertTrue(nodeA.getSuccessors().containsKey("default"));
        assertEquals(nodeB, nodeA.getSuccessors().get("default"));
    }

    @Test
    @DisplayName("Name and timeout getters/setters")
    void testGettersSetters() {
        TestNode node = new TestNode();
        assertEquals("TestNode", node.getName());
        assertEquals(0, node.getTimeoutMs());

        node.setName("CustomName");
        node.setTimeoutMs(5000);
        assertEquals("CustomName", node.getName());
        assertEquals(5000, node.getTimeoutMs());
    }

    @Test
    @DisplayName("execFallback is called on final retry failure")
    void testExecFallback() throws Exception {
        TestNode node = new TestNode(2, 0) {
            @Override
            public Integer execFallback(String prepRes, Exception e) throws Exception {
                return -1;
            }
        };
        node.shouldFail = true;
        node.failUntil = 10;

        FlowContext<Object> shared = new FlowContext<>(null);
        shared.setAttribute("input", "test");

        String action = node.run(shared);

        assertEquals(2, node.execCount);
        assertEquals(-1, (Integer) shared.getAttribute("result"));
    }
}
