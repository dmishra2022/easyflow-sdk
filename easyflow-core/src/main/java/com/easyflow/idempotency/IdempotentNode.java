package com.easyflow.idempotency;

import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Wraps a delegate {@link Node} so that it only executes once per
 * idempotency key, even across checkpoint-and-resume cycles.
 *
 * <p>The idempotency key is extracted from the {@link FlowContext} by a
 * {@link KeyExtractor} supplied at construction time; typical sources are
 * a request id attached to the flow context by the caller, a hash of the
 * current conversation turn, or a case identifier.</p>
 *
 * <p>Behaviour:</p>
 * <ol>
 *   <li>If the key has <em>not</em> been seen before, delegate to the
 *       wrapped node via {@link Node#_run(FlowContext)}, record the key
 *       and the returned action in {@link IdempotencyLedger}, and
 *       optionally register a {@link Compensation}.</li>
 *   <li>If the key <em>has</em> been seen, skip execution and replay the
 *       previously recorded action so the flow routes identically.</li>
 * </ol>
 *
 * <p>Compensation is registered <em>after</em> successful execution so a
 * failed step never has a pending undo. Use
 * {@link Compensations#rollback(FlowContext)} to unwind registered
 * compensations on flow abort.</p>
 */
public class IdempotentNode extends Node<Void, String> {
    private static final Logger log = LoggerFactory.getLogger(IdempotentNode.class);

    /** Extracts the idempotency key from the current flow context. */
    @FunctionalInterface
    public interface KeyExtractor {
        /**
         * Return a non-null, non-blank key that uniquely identifies this
         * invocation across replays, or {@code null} to indicate the
         * caller cannot determine a key (in which case the wrapper falls
         * through to the delegate without recording anything).
         */
        String keyFor(FlowContext<?> shared);
    }

    /** Produces an optional compensation after a successful delegate run. */
    @FunctionalInterface
    public interface CompensationFactory {
        Compensation compensationFor(FlowContext<?> shared, String action);
    }

    private final Node<?, ?> delegate;
    private final KeyExtractor keyExtractor;
    private final CompensationFactory compensationFactory;

    public IdempotentNode(Node<?, ?> delegate, KeyExtractor keyExtractor) {
        this(delegate, keyExtractor, null);
    }

    public IdempotentNode(Node<?, ?> delegate,
                          KeyExtractor keyExtractor,
                          CompensationFactory compensationFactory) {
        super(1, 0);
        this.delegate = delegate;
        this.keyExtractor = keyExtractor;
        this.compensationFactory = compensationFactory;
        if (delegate != null) {
            setName("Idempotent[" + delegate.getName() + "]");
            // mirror successors so Flow routing works
            delegate.getSuccessors().forEach((action, successor) ->
                    this.next(successor, action));
        }
    }

    public Node<?, ?> getDelegate() {
        return delegate;
    }

    @Override
    public Void prep(FlowContext<?> shared) {
        return null;
    }

    @Override
    public String exec(Void prepRes) {
        // All work happens in _run so we can see shared context.
        return null;
    }

    @Override
    public String post(FlowContext<?> shared, Void prepRes, String execRes) {
        return execRes;
    }

    @Override
    public String _run(FlowContext<?> shared) throws Exception {
        if (delegate == null) {
            throw new IllegalStateException("IdempotentNode has no delegate");
        }
        String key = keyExtractor != null ? keyExtractor.keyFor(shared) : null;

        if (key == null || key.isBlank()) {
            // No key -> no idempotency, fall through transparently.
            return delegate._run(shared);
        }

        if (IdempotencyLedger.hasExecuted(shared, key)) {
            String previous = IdempotencyLedger.actionFor(shared, key).orElse("default");
            log.debug("IdempotentNode '{}' skipping key {} (previous action={})",
                    getName(), key, previous);
            AuditSinks.emit(auditEvent(shared, "idempotent.skip")
                    .put("key", key)
                    .put("replayedAction", previous)
                    .put("delegate", delegate.getName())
                    .build());
            return previous;
        }

        String action = delegate._run(shared);
        IdempotencyLedger.record(shared, key, action);
        AuditSinks.emit(auditEvent(shared, "idempotent.record")
                .put("key", key)
                .put("action", action)
                .put("delegate", delegate.getName())
                .build());

        if (compensationFactory != null) {
            Compensation comp = compensationFactory.compensationFor(shared, action);
            if (comp != null) {
                Compensations.register(shared, delegate.getName(), comp);
            }
        }
        return action;
    }
}
