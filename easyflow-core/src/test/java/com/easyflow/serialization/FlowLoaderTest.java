package com.easyflow.serialization;

import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class FlowLoaderTest {

    static class Counter extends Node<Void, String> {
        final AtomicInteger n = new AtomicInteger();
        @Override public Void prep(FlowContext<?> shared) { return null; }
        @Override public String exec(Void prepRes) { n.incrementAndGet(); return "default"; }
        @Override public String post(FlowContext<?> shared, Void prepRes, String execRes) {
            return execRes;
        }
    }

    @Test
    void loadsFlowFromDefinition() throws Exception {
        Counter one = new Counter();
        Counter two = new Counter();

        NodeRegistry reg = new NodeRegistry()
                .register("one", def -> one)
                .register("two", def -> two);

        FlowDefinition def = new FlowDefinition();
        def.setId("f1");
        def.setName("test");
        def.addNode(new NodeDefinition("n1", "one", "one"));
        def.addNode(new NodeDefinition("n2", "two", "two"));
        def.addEdge(new EdgeDefinition("n1", "n2", "default"));

        Flow flow = new FlowLoader(reg).load(def);
        flow.run(new FlowContext<>(null));

        assertEquals(1, one.n.get());
        assertEquals(1, two.n.get());
    }

    @Test
    void rejectsUnknownType() {
        NodeRegistry reg = new NodeRegistry();
        FlowDefinition def = new FlowDefinition();
        def.addNode(new NodeDefinition("n1", "n1", "missing-type"));
        assertThrows(IllegalArgumentException.class, () -> new FlowLoader(reg).load(def));
    }

    @Test
    void rejectsEdgeWithMissingEndpoint() {
        NodeRegistry reg = new NodeRegistry()
                .register("x", d -> new Counter());
        FlowDefinition def = new FlowDefinition();
        def.addNode(new NodeDefinition("n1", "n1", "x"));
        def.addEdge(new EdgeDefinition("n1", "n2", "default"));
        assertThrows(IllegalArgumentException.class, () -> new FlowLoader(reg).load(def));
    }
}
