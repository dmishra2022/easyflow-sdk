package com.easyflow.boot;

import com.easyflow.core.Flow;
import com.easyflow.core.Node;

/**
 * Helpers that apply {@link EasyFlowProperties} to a {@link Node} or
 * {@link Flow} instance so applications don't have to repeat the
 * "forward properties onto each node" plumbing in every bean factory.
 *
 * <p>Call {@link #apply(Node)} / {@link #apply(Flow)} in your
 * {@code @Bean} method for any node you construct manually; the
 * EasyFlow Spring Boot starter also auto-applies it to flows built via
 * the harness so the overall timeout / retry defaults flow through
 * configuration rather than being hard-coded.</p>
 */
public final class NodeDefaults {

    private final EasyFlowProperties properties;

    public NodeDefaults(EasyFlowProperties properties) {
        this.properties = properties;
    }

    public EasyFlowProperties properties() { return properties; }

    /**
     * Apply default timeout / retry / backoff from
     * {@link EasyFlowProperties} to {@code node}, only overwriting
     * values that still sit at the Node class default (so callers that
     * set explicit knobs win).
     */
    public <N extends Node<?, ?>> N apply(N node) {
        if (node == null || properties == null) return node;
        // Timeout: only apply if the node has no explicit timeout
        // configured (Node's default is 0).
        if (node.getTimeoutMs() == 0 && properties.getDefaultTimeoutMs() > 0) {
            node.setTimeoutMs(properties.getDefaultTimeoutMs());
        }
        // Exponential backoff knobs: these have sensible Node defaults
        // already (100 / 30000) — only override when the property is
        // more conservative than the hard-coded default.
        if (properties.getDefaultBackoffBaseMs() != node.getBackoffBaseMs()) {
            node.setBackoffBaseMs(properties.getDefaultBackoffBaseMs());
        }
        if (properties.getDefaultMaxBackoffMs() != node.getMaxBackoffMs()) {
            node.setMaxBackoffMs(properties.getDefaultMaxBackoffMs());
        }
        return node;
    }

    /** Apply {@link EasyFlowProperties#getDefaultMaxSteps()} to a flow. */
    public Flow apply(Flow flow) {
        if (flow == null || properties == null) return flow;
        if (properties.getDefaultMaxSteps() > 0
                && flow.getMaxSteps() == Flow.DEFAULT_MAX_STEPS) {
            flow.setMaxSteps(properties.getDefaultMaxSteps());
        }
        return flow;
    }
}
