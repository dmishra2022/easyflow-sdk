package com.easyflow.resilience;

import java.time.Duration;

/**
 * Simple circuit breaker with three states: {@link State#CLOSED},
 * {@link State#OPEN}, and {@link State#HALF_OPEN}.
 *
 * <p>When the failure count reaches the threshold, the circuit opens and
 * {@link #canExecute()} returns {@code false} until the reset timeout
 * elapses, at which point it transitions to half-open to allow a trial
 * execution.</p>
 */
public class CircuitBreaker {

    public enum State {
        CLOSED, OPEN, HALF_OPEN
    }

    private final int failureThreshold;
    private final Duration resetTimeout;
    private State state = State.CLOSED;
    private int failureCount = 0;
    private long lastFailureTime = 0;

    public CircuitBreaker(int failureThreshold, Duration resetTimeout) {
        if (failureThreshold <= 0) {
            throw new IllegalArgumentException("failureThreshold must be > 0");
        }
        if (resetTimeout.isNegative() || resetTimeout.isZero()) {
            throw new IllegalArgumentException("resetTimeout must be > 0");
        }
        this.failureThreshold = failureThreshold;
        this.resetTimeout = resetTimeout;
    }

    /**
     * Returns {@code true} if execution is allowed, {@code false} if the
     * circuit is open.
     */
    public synchronized boolean canExecute() {
        if (state == State.OPEN) {
            if (System.currentTimeMillis() - lastFailureTime >= resetTimeout.toMillis()) {
                state = State.HALF_OPEN;
                return true;
            }
            return false;
        }
        return true;
    }

    public synchronized void onSuccess() {
        failureCount = 0;
        state = State.CLOSED;
    }

    public synchronized void onFailure() {
        failureCount++;
        lastFailureTime = System.currentTimeMillis();
        if (failureCount >= failureThreshold) {
            state = State.OPEN;
        }
    }

    public State getState() {
        return state;
    }

    public int getFailureCount() {
        return failureCount;
    }
}
