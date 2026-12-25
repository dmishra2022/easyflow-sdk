package com.easyflow.harness.runtime;

import com.easyflow.exception.EasyFlowException;

/**
 * Thrown by {@link CancelAndTimeoutHook} when a caller cancelled the run
 * or the configured wall-clock deadline was reached.
 *
 * <p>Extends {@link EasyFlowException} so the harness loop surfaces it
 * cleanly through {@code Node._run} without being wrapped as a generic
 * execution failure; the harness translates it into
 * {@link com.easyflow.harness.StopReason#CANCELLED} or
 * {@link com.easyflow.harness.StopReason#TIMEOUT}.</p>
 */
public final class CancellationException extends EasyFlowException {
    private static final long serialVersionUID = 1L;

    /** Why the run was cancelled. */
    public enum Kind { CANCELLED, TIMEOUT }

    private final Kind kind;

    public CancellationException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() { return kind; }
}
