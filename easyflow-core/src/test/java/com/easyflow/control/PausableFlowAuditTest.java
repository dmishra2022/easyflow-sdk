package com.easyflow.control;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSink;
import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import com.easyflow.persistence.FlowCheckpoint;
import com.easyflow.persistence.InMemoryFlowPersistence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PausableFlow} must emit {@code flow.pause} and {@code flow.resume}
 * audit events on pause/resume cycles so operators can tell the flow
 * paused on purpose (not crashed).
 */
class PausableFlowAuditTest {

    private final List<AuditEvent> captured = new ArrayList<>();
    private AuditSink previous;

    @BeforeEach
    void installSink() {
        previous = AuditSinks.current();
        AuditSinks.install(captured::add);
    }

    @AfterEach
    void restoreSink() {
        AuditSinks.install(previous);
        captured.clear();
    }

    static class MarkerNode extends Node<Object, Object> {
        boolean ran = false;
        MarkerNode(String name) { super(1, 0); setName(name); }
        @Override public Object prep(FlowContext<?> shared) { return null; }
        @Override public Object exec(Object prepRes) { ran = true; return null; }
        @Override public String post(FlowContext<?> shared, Object p, Object e) { return "default"; }
    }

    static class PauserNode extends MarkerNode {
        PauserNode() { super("pauser"); }
        @Override public Object exec(Object prepRes) {
            PausableFlow self = PausableFlowContext.current();
            if (self != null) self.pause();
            ran = true;
            return null;
        }
    }

    @Test
    void pauseAndResumeCycleEmitsBothEvents() throws Exception {
        PauserNode pauser = new PauserNode();
        MarkerNode downstream = new MarkerNode("downstream");
        pauser.next(downstream);

        PausableFlow flow = new PausableFlow("test-flow");
        flow.registerNode("pauser", pauser);
        flow.registerNode("downstream", downstream);
        flow.start(pauser);

        InMemoryFlowPersistence persistence = new InMemoryFlowPersistence();

        flow.run(new FlowContext<>(null));
        FlowCheckpoint cp = flow.createCheckpoint(persistence);

        assertTrue(captured.stream().anyMatch(e -> "flow.pause".equals(e.type())),
                "expected a flow.pause audit event");

        flow.resume(cp);
        // Keep driving the flow after resume so the downstream node runs.
        flow.run(flow.getCurrentNode() != null ? new FlowContext<>(null) : new FlowContext<>(null));

        long resumeCount = captured.stream().filter(e -> "flow.resume".equals(e.type())).count();
        assertEquals(1, resumeCount, "expected exactly one flow.resume on resume(checkpoint)");
    }
}
