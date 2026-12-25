package com.easyflow.resilience;

/**
 * Thrown when a node's circuit breaker is open and execution is not
 * permitted.
 */
public class CircuitBreakerOpenException extends RuntimeException {

    public CircuitBreakerOpenException(String nodeName) {
        super("Circuit breaker is open for node '" + nodeName + "'");
    }
}
