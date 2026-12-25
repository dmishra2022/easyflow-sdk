package com.easyflow.core;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSink;
import com.easyflow.audit.AuditSinks;
import com.easyflow.exception.FlowStepLimitExceededException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link Flow#setMaxSteps(int)} must cap orchestration, emit
 * {@code flow.stepLimit}, and throw {@link FlowStepLimitExceededException}.
 */
class FlowStepLimitTest {

    private final List<AuditEvent> captured = new ArrayList<>();
    private AuditSink previousSink;

    @BeforeEach
    void installSink() {
        previousSink = AuditSinks.current();
        AuditSinks.install(captured::add);
    }

    @AfterEach
    void removeSink() {
        AuditSinks.install(previousSink);
        captured.clear();
    }

    /** Looping node: default successor is itself so orch spins forever if uncapped. */
    static class LoopNode extends Node<Object, Object> {
        LoopNode() { super(1, 0); setName("loop"); }
        @Override public Object prep(FlowContext<?> shared) { return null; }
        @Override public Object exec(Object prepRes) { return null; }
        @Override public String post(FlowContext<?> shared, Object prepRes, Object execRes) {
            return "default";
        }
    }

    @Test
    void breachingMaxStepsThrowsAndEmitsAudit() {
        LoopNode a = new LoopNode();
        a.next(a); // self-loop

        Flow flow = new Flow(a).setMaxSteps(5);
        FlowStepLimitExceededException ex = assertThrows(
                FlowStepLimitExceededException.class,
                () -> flow.run(new FlowContext<>(null)));

        assertEquals(5, ex.getMaxSteps());
        assertEquals("loop", ex.getLastNodeName());

        boolean sawStepLimit = captured.stream()
                .anyMatch(e -> "flow.stepLimit".equals(e.type()));
        assertTrue(sawStepLimit, "expected a flow.stepLimit audit event");
    }

    @Test
    void stepLimitDefaultsToConservativeCap() {
        Flow flow = new Flow();
        assertEquals(Flow.DEFAULT_MAX_STEPS, flow.getMaxSteps());
    }

    @Test
    void disabledLimitAllowsLongLoopsWithinReason() {
        // Use a small bounded loop; just confirm that disabling doesn't bite.
        LoopNode a = new LoopNode();
        LoopNode b = new LoopNode();
        b.setName("end");
        // One-step chain: a -> b (terminal)
        a.next(b);

        Flow flow = new Flow(a).setMaxSteps(0); // disabled
        assertDoesNotThrow(() -> flow.run(new FlowContext<>(null)));
    }
}
