package com.easyflow.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Builders that create a child {@link FlowContext} scoped under a parent
 * context. Centralises the "copy identity, intersect scopes, import a
 * whitelist of attributes" pattern previously duplicated in
 * {@link com.easyflow.skill.SkillFlow}, and reused by the agent harness
 * when it spins up a sub-agent via {@code asSkill}.
 *
 * <p>Design rules:</p>
 * <ul>
 *   <li>Identity ({@link FlowContextKeys#TENANT_ID},
 *       {@link FlowContextKeys#ACTOR_ID},
 *       {@link FlowContextKeys#CORRELATION_ID},
 *       {@link FlowContextKeys#CASE_ID},
 *       {@link FlowContextKeys#FLOW_ID}) is always copied so audit
 *       events, tool invocations and spans stay correlated.</li>
 *   <li>{@link FlowContextKeys#ACTOR_SCOPES} are intersected with any
 *       {@code scopes} argument: a child can never gain scope its parent
 *       did not already have.</li>
 *   <li>Everything else must be explicitly imported through the keys /
 *       names passed in; the child does <em>not</em> share the parent's
 *       attribute map by reference.</li>
 * </ul>
 */
public final class ScopedContexts {

    private ScopedContexts() {}

    /**
     * Build a fresh child context derived from {@code parent}.
     *
     * @param parent     the outer context whose identity / scopes seed
     *                   the child; may be {@code null} (child gets no
     *                   identity in that case).
     * @param scopes     if non-null, {@link FlowContextKeys#ACTOR_SCOPES}
     *                   on the child is the intersection of this set and
     *                   the parent's scopes; if {@code null}, the
     *                   parent's scopes are copied unchanged.
     * @param importKeys typed keys to copy from parent to child.
     * @param importNames raw attribute names to copy from parent to
     *                   child; taint markers are preserved.
     */
    public static FlowContext<Object> child(FlowContext<?> parent,
                                            Collection<String> scopes,
                                            Collection<FlowContextKey<?>> importKeys,
                                            Collection<String> importNames) {
        FlowContext<Object> child = new FlowContext<>(
                parent != null ? parent.getPayload() : null);

        copyKey(parent, child, FlowContextKeys.TENANT_ID);
        copyKey(parent, child, FlowContextKeys.ACTOR_ID);
        copyKey(parent, child, FlowContextKeys.CORRELATION_ID);
        copyKey(parent, child, FlowContextKeys.CASE_ID);
        copyKey(parent, child, FlowContextKeys.FLOW_ID);

        applyScopes(parent, child, scopes);

        if (parent != null && importKeys != null) {
            for (FlowContextKey<?> k : importKeys) copyKey(parent, child, k);
        }
        if (parent != null && importNames != null) {
            for (String n : importNames) copyAttribute(parent, child, n);
        }
        return child;
    }

    /** Overload where no raw-name imports are needed. */
    public static FlowContext<Object> child(FlowContext<?> parent,
                                            Collection<String> scopes,
                                            Collection<FlowContextKey<?>> importKeys) {
        return child(parent, scopes, importKeys, Collections.emptyList());
    }

    /**
     * Compute the actor-scope intersection that would be installed on a
     * child built with {@link #child(FlowContext, Collection, Collection)}.
     * Exposed so callers can audit / preview the intersection.
     */
    public static List<String> intersectScopes(List<String> parentScopes,
                                               Collection<String> requested) {
        if (requested == null) {
            return parentScopes != null
                    ? new ArrayList<>(parentScopes) : new ArrayList<>();
        }
        if (parentScopes == null) {
            // caller wants narrower scopes than the (absent) parent; honour
            // the explicit list literally
            return new ArrayList<>(new LinkedHashSet<>(requested));
        }
        Set<String> inter = new LinkedHashSet<>(parentScopes);
        inter.retainAll(requested);
        return new ArrayList<>(inter);
    }

    private static void applyScopes(FlowContext<?> parent,
                                    FlowContext<Object> child,
                                    Collection<String> requested) {
        List<String> parentScopes = parent != null
                ? parent.get(FlowContextKeys.ACTOR_SCOPES) : null;
        if (requested != null) {
            child.put(FlowContextKeys.ACTOR_SCOPES,
                    intersectScopes(parentScopes, requested));
        } else if (parentScopes != null) {
            child.put(FlowContextKeys.ACTOR_SCOPES, new ArrayList<>(parentScopes));
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void copyKey(FlowContext<?> src,
                                FlowContext<Object> dst,
                                FlowContextKey<?> key) {
        if (src == null || key == null) return;
        FlowContextKey raw = key;
        Object v = src.get(raw);
        if (v != null) dst.put(raw, v);
    }

    private static void copyAttribute(FlowContext<?> src,
                                      FlowContext<Object> dst,
                                      String name) {
        if (src == null || name == null) return;
        if (!src.hasAttribute(name)) return;
        Object v = src.getAttribute(name);
        if (src.isUntrusted(name)) {
            dst.setAttributeUntrusted(name, v);
        } else {
            dst.setAttribute(name, v);
        }
    }
}
