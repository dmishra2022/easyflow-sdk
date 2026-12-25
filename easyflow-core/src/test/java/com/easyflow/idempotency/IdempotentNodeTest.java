package com.easyflow.idempotency;

import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class IdempotentNodeTest {

    private static class CountingNode extends Node<Void, String> {
        final AtomicInteger invocations = new AtomicInteger();
        @Override public Void prep(FlowContext<?> shared) { return null; }
        @Override public String exec(Void prepRes) {
            invocations.incrementAndGet();
            return "done";
        }
        @Override public String post(FlowContext<?> shared, Void prepRes, String execRes) {
            return execRes;
        }
    }

    @Test
    @DisplayName("Idempotent key is only executed once per flow context")
    void onlyExecutesOnce() throws Exception {
        CountingNode counting = new CountingNode();
        IdempotentNode node = new IdempotentNode(counting, s -> "same-key");
        FlowContext<Object> shared = new FlowContext<>(null);

        assertEquals("done", node._run(shared));
        assertEquals("done", node._run(shared));
        assertEquals("done", node._run(shared));

        assertEquals(1, counting.invocations.get());
        assertTrue(IdempotencyLedger.hasExecuted(shared, "same-key"));
    }

    @Test
    @DisplayName("Different keys execute independently")
    void differentKeysExecuteIndependently() throws Exception {
        CountingNode counting = new CountingNode();
        AtomicInteger seq = new AtomicInteger();
        IdempotentNode node = new IdempotentNode(counting,
                s -> "k-" + seq.incrementAndGet());
        FlowContext<Object> shared = new FlowContext<>(null);

        node._run(shared);
        node._run(shared);
        node._run(shared);

        assertEquals(3, counting.invocations.get());
    }

    @Test
    @DisplayName("Null key falls through without touching the ledger")
    void nullKeyFallsThrough() throws Exception {
        CountingNode counting = new CountingNode();
        IdempotentNode node = new IdempotentNode(counting, s -> null);
        FlowContext<Object> shared = new FlowContext<>(null);

        node._run(shared);
        node._run(shared);

        assertEquals(2, counting.invocations.get());
        assertTrue(IdempotencyLedger.snapshot(shared).isEmpty());
    }

    @Test
    @DisplayName("Compensation registered on success and runs on rollback")
    void compensationRunsOnRollback() throws Exception {
        CountingNode counting = new CountingNode();
        AtomicInteger undo = new AtomicInteger();
        IdempotentNode node = new IdempotentNode(counting, s -> "k1",
                (ctx, action) -> s -> undo.incrementAndGet());

        FlowContext<Object> shared = new FlowContext<>(null);
        node._run(shared);
        assertEquals(1, Compensations.registered(shared).size());

        int ran = Compensations.rollback(shared);
        assertEquals(1, ran);
        assertEquals(1, undo.get());
        assertEquals(0, Compensations.registered(shared).size());
    }
}
