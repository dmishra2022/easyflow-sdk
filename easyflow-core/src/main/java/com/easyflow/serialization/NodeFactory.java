package com.easyflow.serialization;

import com.easyflow.core.Node;

/**
 * Builds a concrete {@link Node} from a {@link NodeDefinition}. One
 * factory per node type is registered on a {@link NodeRegistry}.
 *
 * <p>Factories may read {@link NodeDefinition#getConfig()} to parameterise
 * the created node (timeouts, retries, prompts, etc.).</p>
 */
@FunctionalInterface
public interface NodeFactory {
    Node<?, ?> create(NodeDefinition definition);
}
