package com.easyflow.core;

import java.util.Objects;

/**
 * Strongly-typed key for values stored on a {@link FlowContext}'s attribute
 * map. Replaces magic strings such as {@code "agentContext"} with a typed
 * handle that encodes both the attribute name and its value type.
 *
 * <p>Keys are value-equal: two {@code FlowContextKey} instances with the
 * same name are considered equal, regardless of declared type. Prefer
 * declaring keys as {@code public static final} constants on a holder class
 * (see {@link FlowContextKeys}) so the type parameter is captured once.</p>
 *
 * <pre>
 *   public static final FlowContextKey&lt;AgentContext&gt; AGENT_CONTEXT =
 *       FlowContextKey.of("agentContext");
 *
 *   // store
 *   shared.put(AGENT_CONTEXT, agentContext);
 *   // read
 *   AgentContext ctx = shared.get(AGENT_CONTEXT);
 * </pre>
 *
 * @param <T> the type of value this key refers to
 */
public final class FlowContextKey<T> {

    private final String name;

    private FlowContextKey(String name) {
        this.name = Objects.requireNonNull(name, "name");
    }

    /**
     * Create a new typed key with the given attribute name.
     */
    public static <T> FlowContextKey<T> of(String name) {
        return new FlowContextKey<>(name);
    }

    public String name() {
        return name;
    }

    @Override
    public boolean equals(Object o) {
        return (o instanceof FlowContextKey<?> other) && name.equals(other.name);
    }

    @Override
    public int hashCode() {
        return name.hashCode();
    }

    @Override
    public String toString() {
        return "FlowContextKey[" + name + "]";
    }
}
