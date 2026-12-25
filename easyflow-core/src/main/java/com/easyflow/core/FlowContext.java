package com.easyflow.core;

import java.io.Serializable;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Typed, mutable shared context passed through a flow's node chain.
 *
 * <p>Replaces {@code Map<String, Object>} with a first-class context object
 * that provides type-safe attribute access and a strongly-typed payload.</p>
 *
 * <p>Each attribute slot additionally carries a trust marker. Values
 * written via {@link #putUntrusted(FlowContextKey, Object)} /
 * {@link #setAttributeUntrusted(String, Object)} are tagged as derived
 * from an untrusted source (user chat input, uploaded documents, scraped
 * web content). Nodes that interpolate values into LLM prompts or route
 * them to tool slots marked {@code trustedOnly=true} must reject tainted
 * attributes; see {@code AgentNode} and {@code ToolExecutorNode} for the
 * enforcement points.</p>
 *
 * @param <T> the type of the payload carried by this context
 */
public class FlowContext<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    private final T payload;
    private final Map<String, Object> attributes = new HashMap<>();
    private final Set<String> untrusted = new HashSet<>();

    public FlowContext(T payload) {
        this.payload = payload;
    }

    public T getPayload() {
        return payload;
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    @SuppressWarnings("unchecked")
    public <V> V getAttribute(String key) {
        return (V) attributes.get(key);
    }

    public <V> V getAttribute(String key, V defaultValue) {
        V value = (V) attributes.get(key);
        return value != null ? value : defaultValue;
    }

    public void setAttribute(String key, Object value) {
        attributes.put(key, value);
        untrusted.remove(key);
    }

    public void removeAttribute(String key) {
        attributes.remove(key);
        untrusted.remove(key);
    }

    public boolean hasAttribute(String key) {
        return attributes.containsKey(key);
    }

    /* ------------------------------------------------------------------ */
    /*  Untrusted-content taint (v0.3)                                     */
    /* ------------------------------------------------------------------ */

    /**
     * Store a value and mark it as derived from an <em>untrusted</em>
     * source (end-user chat input, uploaded files, external HTTP content).
     * Nodes that forward values to the LLM or to trusted-only tool slots
     * must consult {@link #isUntrusted(String)} and refuse to pass tainted
     * input along.
     */
    public void setAttributeUntrusted(String key, Object value) {
        attributes.put(key, value);
        untrusted.add(key);
    }

    /**
     * Typed variant of {@link #setAttributeUntrusted(String, Object)}.
     */
    public <V> void putUntrusted(FlowContextKey<V> key, V value) {
        setAttributeUntrusted(key.name(), value);
    }

    /**
     * Returns {@code true} when the value stored under the given attribute
     * name is tagged untrusted.
     */
    public boolean isUntrusted(String key) {
        return untrusted.contains(key);
    }

    /**
     * Returns {@code true} when the value stored under the given typed key
     * is tagged untrusted.
     */
    public boolean isUntrusted(FlowContextKey<?> key) {
        return isUntrusted(key.name());
    }

    /**
     * Read-only view of all attribute names currently tagged untrusted.
     */
    public Set<String> untrustedKeys() {
        return Collections.unmodifiableSet(untrusted);
    }

    /* ------------------------------------------------------------------ */
    /*  Typed accessors ({@link FlowContextKey})                           */
    /* ------------------------------------------------------------------ */

    /**
     * Read a value using a strongly-typed {@link FlowContextKey}. Returns
     * {@code null} if the attribute is absent.
     */
    @SuppressWarnings("unchecked")
    public <V> V get(FlowContextKey<V> key) {
        return (V) attributes.get(key.name());
    }

    /**
     * Read a value with a default fallback.
     */
    public <V> V get(FlowContextKey<V> key, V defaultValue) {
        V value = get(key);
        return value != null ? value : defaultValue;
    }

    /**
     * Store a value under a strongly-typed {@link FlowContextKey}.
     */
    public <V> void put(FlowContextKey<V> key, V value) {
        attributes.put(key.name(), value);
        untrusted.remove(key.name());
    }

    /**
     * Remove the value stored under the given typed key.
     */
    public void remove(FlowContextKey<?> key) {
        attributes.remove(key.name());
        untrusted.remove(key.name());
    }

    /**
     * Returns {@code true} if a value is present under the given typed key.
     */
    public boolean has(FlowContextKey<?> key) {
        return attributes.containsKey(key.name());
    }

    @Override
    public String toString() {
        return "FlowContext{payload=" + payload + ", attributes=" + attributes + "}";
    }
}
