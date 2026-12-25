package com.easyflow.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Covers {@link BatchNode}: an {@code Iterable<P>} is mapped to a
 * {@code List<E>} by invoking {@link BatchNode#execItem(Object)} per item.
 */
class BatchNodeTest {

    static class SquareBatchNode extends BatchNode<Integer, Integer> {
        @Override
        public Iterable<Integer> prep(FlowContext<?> shared) {
            return List.of(1, 2, 3, 4);
        }

        @Override
        protected Integer execItem(Integer item) {
            return item * item;
        }

        @Override
        public String post(FlowContext<?> shared, Iterable<Integer> prepRes, List<Integer> execRes) {
            shared.setAttribute("squares", execRes);
            return "default";
        }
    }

    @Test
    void batchNodeMapsEveryItem() throws Exception {
        FlowContext<Object> shared = new FlowContext<>(null);
        new SquareBatchNode().run(shared);

        assertEquals(List.of(1, 4, 9, 16), shared.getAttribute("squares"));
    }
}
