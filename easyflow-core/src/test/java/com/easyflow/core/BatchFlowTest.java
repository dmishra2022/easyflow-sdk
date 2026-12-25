package com.easyflow.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers {@link BatchFlow} and {@link ParallelBatchFlow} orchestration
 * semantics: a sub-orchestration is run once per batch parameter set and
 * each run sees the merged parameters.
 */
class BatchFlowTest {

    /** Node that records the batch parameter it saw on each run. */
    static class RecordingNode extends Node<Object, Object> {
        final List<Object> seen = new CopyOnWriteArrayList<>();

        @Override
        public Object prep(FlowContext<?> shared) {
            // Use effectiveParams() so parallel subtasks see their own
            // per-batch values rather than racing on the shared Node.params.
            return effectiveParams().get("item");
        }

        @Override
        public Object exec(Object prepRes) {
            seen.add(prepRes);
            return prepRes;
        }

        @Override
        public String post(FlowContext<?> shared, Object prepRes, Object execRes) {
            return "default";
        }
    }

    static class ThreeItemBatchFlow extends BatchFlow {
        ThreeItemBatchFlow(Node<?, ?> start) { super(start); }

        @Override
        public Iterable<Map<String, Object>> prepBatch(FlowContext<?> shared) {
            return List.of(
                    Map.of("item", "a"),
                    Map.of("item", "b"),
                    Map.of("item", "c"));
        }
    }

    static class ThreeItemParallelBatchFlow extends ParallelBatchFlow {
        ThreeItemParallelBatchFlow(Node<?, ?> start) { super(start); }

        @Override
        public Iterable<Map<String, Object>> prepBatch(FlowContext<?> shared) {
            return List.of(
                    Map.of("item", "a"),
                    Map.of("item", "b"),
                    Map.of("item", "c"));
        }
    }

    @Test
    void sequentialBatchFlowRunsOncePerBatchParam() throws Exception {
        RecordingNode node = new RecordingNode();
        BatchFlow flow = new ThreeItemBatchFlow(node);

        flow.run(new FlowContext<>(null));

        assertEquals(List.of("a", "b", "c"), new ArrayList<>(node.seen));
    }

    @Test
    void parallelBatchFlowRunsEveryBatchParam() throws Exception {
        RecordingNode node = new RecordingNode();
        ParallelBatchFlow flow = new ThreeItemParallelBatchFlow(node);

        flow.run(new FlowContext<>(null));

        // Order is not guaranteed under virtual threads; assert content.
        assertEquals(3, node.seen.size());
        assertTrue(node.seen.contains("a"));
        assertTrue(node.seen.contains("b"));
        assertTrue(node.seen.contains("c"));
    }
}
