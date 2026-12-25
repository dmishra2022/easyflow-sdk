package com.easyflow.idempotency;

import com.easyflow.core.FlowContext;

/**
 * Undo action for a step that has already produced an externally
 * observable side effect (e.g. a successful HTTP POST to a payment
 * gateway, a database write).
 *
 * <p>Compensations are registered on the {@link FlowContext} via
 * {@link Compensations#register(FlowContext, String, Compensation)}
 * after the step succeeds, and are replayed in LIFO order by
 * {@link Compensations#rollback(FlowContext)} when the flow decides to
 * abort. The ordering guarantees are deliberately simple: this is a
 * best-effort saga executor, not a transaction manager.</p>
 */
@FunctionalInterface
public interface Compensation {
    /**
     * Perform the undo. Should be idempotent and non-throwing in the
     * common case; exceptions are logged by {@link Compensations#rollback}
     * and swallowed so one failing compensation does not stop the others.
     */
    void run(FlowContext<?> shared) throws Exception;
}
