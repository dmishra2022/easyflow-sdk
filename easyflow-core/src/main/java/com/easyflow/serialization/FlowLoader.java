package com.easyflow.serialization;

import com.easyflow.core.Flow;
import com.easyflow.core.Node;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Converts a {@link FlowDefinition} into an executable {@link Flow}.
 *
 * <p>Lookup rules:</p>
 * <ol>
 *   <li>Each {@link NodeDefinition} is instantiated by the
 *       {@link NodeFactory} registered under its {@link NodeDefinition#getType()}
 *       on the supplied {@link NodeRegistry}.</li>
 *   <li>Each {@link EdgeDefinition} wires a successor using
 *       {@link Node#next(Node, String)}.</li>
 *   <li>The first node declared in {@link FlowDefinition#getNodes()} is
 *       chosen as the start node (callers can set a different start by
 *       reordering the list).</li>
 * </ol>
 *
 * <p>The loader surfaces strict errors — unknown node types, missing
 * endpoints — as {@link IllegalArgumentException} so misconfigured
 * definitions fail at load time rather than at run time.</p>
 */
public class FlowLoader {

    private final NodeRegistry registry;

    public FlowLoader(NodeRegistry registry) {
        this.registry = registry;
    }

    public Flow load(FlowDefinition definition) {
        if (definition == null) throw new IllegalArgumentException("definition is required");
        if (definition.getNodes() == null || definition.getNodes().isEmpty()) {
            throw new IllegalArgumentException("flow definition has no nodes");
        }

        Map<String, Node<?, ?>> builtNodes = new LinkedHashMap<>();
        for (NodeDefinition nd : definition.getNodes()) {
            NodeFactory factory = registry.get(nd.getType());
            if (factory == null) {
                throw new IllegalArgumentException("Unknown node type: '" + nd.getType()
                        + "'. Registered: " + registry.registeredTypes());
            }
            Node<?, ?> node = factory.create(nd);
            if (node == null) {
                throw new IllegalStateException("Factory for '" + nd.getType()
                        + "' returned null");
            }
            if (nd.getName() != null) node.setName(nd.getName());
            if (builtNodes.containsKey(nd.getId())) {
                throw new IllegalArgumentException("Duplicate node id: " + nd.getId());
            }
            builtNodes.put(nd.getId(), node);
        }

        if (definition.getEdges() != null) {
            for (EdgeDefinition edge : definition.getEdges()) {
                Node<?, ?> from = require(builtNodes, edge.getFrom(), "edge.from");
                Node<?, ?> to   = require(builtNodes, edge.getTo(), "edge.to");
                from.next(to, edge.getAction() != null ? edge.getAction() : "default");
            }
        }

        Node<?, ?> start = builtNodes.values().iterator().next();
        return new Flow(start);
    }

    private static Node<?, ?> require(Map<String, Node<?, ?>> built, String id, String role) {
        Node<?, ?> n = built.get(id);
        if (n == null) {
            throw new IllegalArgumentException(role + " references unknown node id '" + id + "'");
        }
        return n;
    }
}
