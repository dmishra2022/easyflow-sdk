package com.easyflow.examples;

import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RagPipelineFlowTest {

    private static class TestNode extends Node<String, String> {
        @Override
        public String prep(FlowContext<?> shared) {
            return "input";
        }

        @Override
        public String exec(String input) throws Exception {
            return input + "-processed";
        }

        @Override
        public String post(FlowContext<?> shared, String prepRes, String execRes) {
            return "next";
        }
    }

    @Test
    void testBuildRagPipelineFlow() {
        TestNode retrieve = new TestNode();
        TestNode augment = new TestNode();
        TestNode generate = new TestNode();

        Flow flow = RagPipelineFlow.build(retrieve, augment, generate);

        assertNotNull(flow);
        assertNotNull(flow.getStartNode());
    }

    @Test
    void testBuildRagPipelineWithRerank() {
        TestNode retrieve = new TestNode();
        TestNode rerank = new TestNode();
        TestNode augment = new TestNode();
        TestNode generate = new TestNode();

        Flow flow = RagPipelineFlow.buildWithRerank(retrieve, rerank, augment, generate);

        assertNotNull(flow);
        assertNotNull(flow.getStartNode());
    }
}
