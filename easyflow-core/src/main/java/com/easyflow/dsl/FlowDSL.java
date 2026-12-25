package com.easyflow.dsl;

import com.easyflow.core.Flow;
import com.easyflow.core.Node;

/**
 * Fluent DSL for building EasyFlow {@link Flow} graphs programmatically.
 *
 * <p>Example usage:</p>
 * <pre>
 *   Flow flow = FlowDSL.flow()
 *       .start(nodeA)
 *       .then(nodeB, "success")
 *       .then(nodeC, "failure")
 *       .build();
 * </pre>
 *
 * <p>A convenience {@link com.easyflow.EasyFlow} facade exposes the same
 * entry point as {@code EasyFlow.flow()} for naming consistency with the
 * library name.</p>
 */
public final class FlowDSL {

    private FlowDSL() {
    }

    /**
     * Create a new flow builder.
     */
    public static FlowBuilder flow() {
        return new FlowBuilder();
    }

    /**
     * Fluent builder for constructing flow graphs.
     */
    public static class FlowBuilder {

        private final Flow flow;
        private Node<?, ?> currentNode;

        public FlowBuilder() {
            this.flow = new Flow();
        }

        /**
         * Set the start node of the flow.
         */
        public FlowBuilder start(Node<?, ?> node) {
            flow.start(node);
            this.currentNode = node;
            return this;
        }

        /**
         * Chain a node after the current node with a specific action label.
         */
        public FlowBuilder then(Node<?, ?> node, String action) {
            if (currentNode == null) {
                throw new IllegalStateException("No start node defined. Call start() first.");
            }
            currentNode.next(node, action);
            this.currentNode = node;
            return this;
        }

        /**
         * Chain a node after the current node using the {@code "default"} action.
         */
        public FlowBuilder then(Node<?, ?> node) {
            return then(node, "default");
        }

        /**
         * Build and return the {@link Flow}.
         */
        public Flow build() {
            if (flow.getStartNode() == null) {
                throw new IllegalStateException("Flow must have a start node. Call start() first.");
            }
            return flow;
        }
    }
}
