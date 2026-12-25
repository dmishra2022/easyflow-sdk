package com.easyflow.examples;

import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MultiAgentDebateFlowTest {

    private static class TestNode extends Node<String, String> {
        @Override
        public String prep(FlowContext<?> shared) {
            return "input";
        }

        @Override
        public String exec(String input) throws Exception {
            return input + "-debated";
        }

        @Override
        public String post(FlowContext<?> shared, String prepRes, String execRes) {
            return "next";
        }
    }

    @Test
    void testBuildMultiAgentDebateFlow() {
        TestNode agentA = new TestNode();
        TestNode agentB = new TestNode();
        TestNode judge = new TestNode();

        Flow flow = MultiAgentDebateFlow.build(agentA, agentB, judge);

        assertNotNull(flow);
        assertNotNull(flow.getStartNode());
    }
}
