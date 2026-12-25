package com.easyflow.core;

import com.easyflow.exception.FlowTimeoutException;
import com.easyflow.resilience.CircuitBreaker;
import com.easyflow.resilience.CircuitBreakerOpenException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class NodeResilienceTest {

    private static class FailingNode extends Node<String, Integer> {
        AtomicInteger execCount = new AtomicInteger(0);
        boolean shouldFail = true;

        FailingNode() {
            super(3, 0);
        }

        FailingNode(int maxRetries, long waitDelayMs, long timeoutMs,
                    boolean useExponentialBackoff, long backoffBaseMs, long maxBackoffMs) {
            super(maxRetries, waitDelayMs, timeoutMs, useExponentialBackoff, backoffBaseMs, maxBackoffMs);
        }

        FailingNode(int maxRetries, long waitDelayMs, long timeoutMs) {
            super(maxRetries, waitDelayMs, timeoutMs);
        }

        @Override
        public String prep(FlowContext<?> shared) {
            return "input";
        }

        @Override
        public Integer exec(String input) throws Exception {
            execCount.incrementAndGet();
            if (shouldFail) {
                throw new RuntimeException("Simulated failure");
            }
            return input.length();
        }

        @Override
        public String post(FlowContext<?> shared, String prepRes, Integer execRes) {
            return "done";
        }
    }

    @Test
    @DisplayName("Circuit breaker opens and rejects execution")
    void testCircuitBreakerRejects() throws Exception {
        FailingNode node = new FailingNode(1, 0, 0);
        CircuitBreaker cb = new CircuitBreaker(2, Duration.ofSeconds(10));
        node.setCircuitBreaker(cb);
        node.shouldFail = true;

        // First failure — circuit stays closed
        try {
            node.run(new FlowContext<>(null));
            fail("Expected exception on first failure");
        } catch (Exception e) {
            // Expected — node fails
        }

        // Second failure — circuit opens
        try {
            node.run(new FlowContext<>(null));
            fail("Expected exception on second failure");
        } catch (Exception e) {
            // Expected
        }

        assertEquals(CircuitBreaker.State.OPEN, cb.getState());

        // Third attempt — circuit breaker should reject immediately
        assertThrows(CircuitBreakerOpenException.class, () -> node.run(new FlowContext<>(null)));
    }

    @Test
    @DisplayName("Circuit breaker allows execution after success")
    void testCircuitBreakerRecovers() throws Exception {
        FailingNode node = new FailingNode(1, 0, 0);
        CircuitBreaker cb = new CircuitBreaker(1, Duration.ofMillis(100));
        node.setCircuitBreaker(cb);

        // Force circuit open
        node.shouldFail = true;
        try {
            node.run(new FlowContext<>(null));
        } catch (Exception e) {
            // Expected
        }
        assertEquals(CircuitBreaker.State.OPEN, cb.getState());

        // Wait for reset timeout
        Thread.sleep(150);

        // Circuit should be half-open, allow execution
        node.shouldFail = false;
        String result = node.run(new FlowContext<>(null));
        assertEquals("done", result);
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());
    }

    @Test
    @DisplayName("Exponential backoff is configured")
    void testExponentialBackoffConfig() {
        FailingNode node = new FailingNode(3, 0, 0, true, 200, 10000);
        assertTrue(node.isUseExponentialBackoff());
        assertEquals(200, node.getBackoffBaseMs());
        assertEquals(10000, node.getMaxBackoffMs());
    }

    @Test
    @DisplayName("Fixed delay is default when exponential backoff disabled")
    void testFixedDelayDefault() {
        FailingNode node = new FailingNode(3, 1000, 0);
        assertFalse(node.isUseExponentialBackoff());
        assertEquals(1000, node.waitDelayMs);
    }
}
