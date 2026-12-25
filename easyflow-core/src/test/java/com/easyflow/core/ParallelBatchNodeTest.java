package com.easyflow.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ParallelBatchNodeTest {

    private static class TestParallelBatchNode extends ParallelBatchNode<String, Integer> {

        TestParallelBatchNode() {
            super();
        }

        TestParallelBatchNode(int maxRetries, long waitDelayMs, long timeoutMs) {
            super(maxRetries, waitDelayMs, timeoutMs);
        }

        @Override
        public Iterable<String> prep(FlowContext<?> shared) {
            return List.of("input");
        }

        @Override
        protected Integer execItem(String item) throws Exception {
            return item.length();
        }

        @Override
        public String post(FlowContext<?> shared, Iterable<String> prepRes, List<Integer> execRes) {
            return "done";
        }
    }

    @Test
    @DisplayName("Parallel batch execution returns results in order")
    void testParallelExecution() throws Exception {
        TestParallelBatchNode node = new TestParallelBatchNode();

        List<Integer> results = node.exec(Arrays.asList("hello", "world", "java"));

        assertEquals(3, results.size());
        assertEquals(5, results.get(0));
        assertEquals(5, results.get(1));
        assertEquals(4, results.get(2));
    }

    @Test
    @DisplayName("Parallel batch with null input returns empty list")
    void testNullInput() throws Exception {
        TestParallelBatchNode node = new TestParallelBatchNode();

        List<Integer> results = node.exec(null);

        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("Parallel batch with empty input returns empty list")
    void testEmptyInput() throws Exception {
        TestParallelBatchNode node = new TestParallelBatchNode();

        List<Integer> results = node.exec(Arrays.asList());

        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("Parallel batch node inherits timeout setting")
    void testTimeoutInheritance() {
        TestParallelBatchNode node = new TestParallelBatchNode(3, 100, 5000);
        assertEquals(5000, node.getTimeoutMs());
    }
}
