package com.easyflow.idempotency;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.FlowContextKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * Stack of registered {@link Compensation}s for the current flow.
 *
 * <p>Compensations are pushed onto a per-{@link FlowContext} stack as
 * side-effecting steps succeed. On flow failure (or by explicit caller
 * decision) {@link #rollback(FlowContext)} pops every registered
 * compensation in LIFO order and runs it. Compensation failures are
 * logged and reported as {@code compensation.error} audit events but do
 * not stop subsequent compensations from running.</p>
 */
public final class Compensations {
    private static final Logger log = LoggerFactory.getLogger(Compensations.class);

    /** Attribute slot for the compensation stack. */
    public static final FlowContextKey<Deque<Entry>> KEY =
            FlowContextKey.of("easyflow.idempotency.compensations");

    public record Entry(String name, Compensation action) {}

    private Compensations() {}

    private static Deque<Entry> ensureStack(FlowContext<?> shared) {
        Deque<Entry> stack = shared.get(KEY);
        if (stack == null) {
            stack = new ArrayDeque<>();
            shared.put(KEY, stack);
        }
        return stack;
    }

    /**
     * Register a compensation to run during rollback.
     *
     * @param name   human-readable label used in audit events and logs
     * @param action the undo action; may be {@code null} to no-op
     */
    public static void register(FlowContext<?> shared, String name, Compensation action) {
        if (action == null) return;
        ensureStack(shared).push(new Entry(name, action));
    }

    /** Return a copy of the registered compensations without consuming them. */
    public static List<Entry> registered(FlowContext<?> shared) {
        Deque<Entry> stack = shared.get(KEY);
        return stack != null
                ? Collections.unmodifiableList(new ArrayList<>(stack))
                : Collections.emptyList();
    }

    /**
     * Pop and run every registered compensation in LIFO order. Returns
     * the number of compensations that executed (regardless of success).
     */
    public static int rollback(FlowContext<?> shared) {
        Deque<Entry> stack = shared.get(KEY);
        if (stack == null || stack.isEmpty()) return 0;
        String flowId = shared.get(FlowContextKeys.FLOW_ID);
        int ran = 0;
        while (!stack.isEmpty()) {
            Entry e = stack.pop();
            try {
                e.action().run(shared);
                AuditSinks.emit(AuditEvent.builder("compensation.applied")
                        .flowId(flowId).nodeName(e.name()).build());
            } catch (Exception ex) {
                log.warn("Compensation '{}' failed", e.name(), ex);
                AuditSinks.emit(AuditEvent.builder("compensation.error")
                        .flowId(flowId).nodeName(e.name())
                        .put("error", ex.getClass().getSimpleName())
                        .put("message", ex.getMessage())
                        .build());
            }
            ran++;
        }
        return ran;
    }

    /** Add every entry from {@code source} to {@code shared}'s stack. */
    public static void addAll(FlowContext<?> shared, Collection<Entry> source) {
        if (source == null) return;
        Deque<Entry> stack = ensureStack(shared);
        for (Entry e : source) stack.push(e);
    }
}
