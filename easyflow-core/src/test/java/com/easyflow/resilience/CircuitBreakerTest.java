package com.easyflow.resilience;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class CircuitBreakerTest {

    @Test
    @DisplayName("Initial state is CLOSED")
    void testInitialState() {
        CircuitBreaker cb = new CircuitBreaker(3, Duration.ofSeconds(10));
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());
        assertTrue(cb.canExecute());
    }

    @Test
    @DisplayName("Opens after failure threshold is reached")
    void testOpensAfterThreshold() {
        CircuitBreaker cb = new CircuitBreaker(3, Duration.ofSeconds(10));

        assertTrue(cb.canExecute());
        cb.onFailure();
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());

        assertTrue(cb.canExecute());
        cb.onFailure();
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());

        assertTrue(cb.canExecute());
        cb.onFailure();
        assertEquals(CircuitBreaker.State.OPEN, cb.getState());

        // Circuit is open — execution not permitted
        assertFalse(cb.canExecute());
    }

    @Test
    @DisplayName("Half-open after reset timeout elapses")
    void testHalfOpenAfterReset() throws InterruptedException {
        CircuitBreaker cb = new CircuitBreaker(1, Duration.ofMillis(100));

        cb.onFailure();
        assertEquals(CircuitBreaker.State.OPEN, cb.getState());
        assertFalse(cb.canExecute());

        // Wait for reset timeout
        Thread.sleep(150);

        // Should transition to half-open
        assertTrue(cb.canExecute());
        assertEquals(CircuitBreaker.State.HALF_OPEN, cb.getState());
    }

    @Test
    @DisplayName("Success in half-open closes the circuit")
    void testSuccessClosesCircuit() throws InterruptedException {
        CircuitBreaker cb = new CircuitBreaker(1, Duration.ofMillis(100));

        cb.onFailure();
        assertEquals(CircuitBreaker.State.OPEN, cb.getState());

        Thread.sleep(150);
        assertTrue(cb.canExecute());
        assertEquals(CircuitBreaker.State.HALF_OPEN, cb.getState());

        cb.onSuccess();
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());
        assertTrue(cb.canExecute());
    }

    @Test
    @DisplayName("Failure in half-open reopens the circuit")
    void testFailureReopensCircuit() throws InterruptedException {
        CircuitBreaker cb = new CircuitBreaker(1, Duration.ofMillis(100));

        cb.onFailure();
        Thread.sleep(150);
        assertTrue(cb.canExecute());
        assertEquals(CircuitBreaker.State.HALF_OPEN, cb.getState());

        cb.onFailure();
        assertEquals(CircuitBreaker.State.OPEN, cb.getState());
        assertFalse(cb.canExecute());
    }

    @Test
    @DisplayName("Resets failure count on success")
    void testResetsFailureCount() {
        CircuitBreaker cb = new CircuitBreaker(3, Duration.ofSeconds(10));

        cb.onFailure();
        cb.onFailure();
        assertEquals(2, cb.getFailureCount());

        cb.onSuccess();
        assertEquals(0, cb.getFailureCount());
        assertEquals(CircuitBreaker.State.CLOSED, cb.getState());
    }

    @Test
    @DisplayName("Rejects invalid configuration")
    void testInvalidConfig() {
        assertThrows(IllegalArgumentException.class,
                () -> new CircuitBreaker(0, Duration.ofSeconds(10)));
        assertThrows(IllegalArgumentException.class,
                () -> new CircuitBreaker(3, Duration.ofSeconds(0)));
        assertThrows(IllegalArgumentException.class,
                () -> new CircuitBreaker(3, Duration.ofSeconds(-1)));
    }
}
