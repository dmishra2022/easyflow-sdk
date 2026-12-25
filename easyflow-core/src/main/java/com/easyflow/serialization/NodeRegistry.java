package com.easyflow.serialization;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Registry of {@link NodeFactory factories} keyed by the type-name used in
 * {@link NodeDefinition#getType()}.
 *
 * <p>Applications create one registry at startup, register the node types
 * their flows can reference, and pass it to {@link FlowLoader}. The core
 * module intentionally does not register any factories so the SDK stays
 * dependency-free; module-specific registries (e.g. for Spring AI's
 * {@code AgentNode}) can ship their own convenience helpers.</p>
 */
public class NodeRegistry {

    private final Map<String, NodeFactory> factories = new LinkedHashMap<>();

    public NodeRegistry register(String type, NodeFactory factory) {
        if (type == null || factory == null) {
            throw new IllegalArgumentException("type and factory are required");
        }
        factories.put(type, factory);
        return this;
    }

    public NodeFactory get(String type) {
        return factories.get(type);
    }

    public boolean contains(String type) {
        return factories.containsKey(type);
    }

    public Set<String> registeredTypes() {
        return Collections.unmodifiableSet(factories.keySet());
    }
}
