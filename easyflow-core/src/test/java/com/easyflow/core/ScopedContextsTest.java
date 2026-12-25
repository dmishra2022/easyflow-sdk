package com.easyflow.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ScopedContexts#child} is the centralised identity /
 * scope-intersection / import helper shared by {@code SkillFlow} and
 * (eventually) the agent harness. These tests pin the rules so changes
 * are intentional.
 */
class ScopedContextsTest {

    @Test
    void identityIsCopiedToChild() {
        FlowContext<Object> parent = new FlowContext<>(null);
        parent.put(FlowContextKeys.TENANT_ID, "t1");
        parent.put(FlowContextKeys.ACTOR_ID, "alice");
        parent.put(FlowContextKeys.CORRELATION_ID, "c1");
        parent.put(FlowContextKeys.FLOW_ID, "f1");
        parent.put(FlowContextKeys.CASE_ID, "case1");

        FlowContext<Object> child = ScopedContexts.child(parent, null, List.of());

        assertEquals("t1", child.get(FlowContextKeys.TENANT_ID));
        assertEquals("alice", child.get(FlowContextKeys.ACTOR_ID));
        assertEquals("c1", child.get(FlowContextKeys.CORRELATION_ID));
        assertEquals("f1", child.get(FlowContextKeys.FLOW_ID));
        assertEquals("case1", child.get(FlowContextKeys.CASE_ID));
    }

    @Test
    void scopesAreIntersectedWithRequested() {
        FlowContext<Object> parent = new FlowContext<>(null);
        parent.put(FlowContextKeys.ACTOR_SCOPES, List.of("read", "write", "admin"));

        FlowContext<Object> child = ScopedContexts.child(
                parent, List.of("read", "write", "nope"), List.of());

        // nope was never on parent, admin was dropped
        assertEquals(List.of("read", "write"), child.get(FlowContextKeys.ACTOR_SCOPES));
    }

    @Test
    void requestedScopesHonouredWhenParentHasNone() {
        FlowContext<Object> parent = new FlowContext<>(null);
        FlowContext<Object> child = ScopedContexts.child(
                parent, List.of("read"), List.of());
        assertEquals(List.of("read"), child.get(FlowContextKeys.ACTOR_SCOPES));
    }

    @Test
    void nullRequestedScopesCopiesParentUnchanged() {
        FlowContext<Object> parent = new FlowContext<>(null);
        parent.put(FlowContextKeys.ACTOR_SCOPES, List.of("read", "write"));
        FlowContext<Object> child = ScopedContexts.child(parent, null, List.of());
        assertEquals(List.of("read", "write"), child.get(FlowContextKeys.ACTOR_SCOPES));
    }

    @Test
    void importsByKeyAreCopied() {
        FlowContext<Object> parent = new FlowContext<>(null);
        FlowContextKey<String> key = FlowContextKey.of("my.key");
        parent.put(key, "value");

        FlowContext<Object> child = ScopedContexts.child(parent, null, List.of(key));
        assertEquals("value", child.get(key));
    }

    @Test
    void importsByNamePreserveTaintMarker() {
        FlowContext<Object> parent = new FlowContext<>(null);
        parent.setAttributeUntrusted("user.input", "<script>alert()</script>");
        parent.setAttribute("doc.name", "lease.pdf");

        FlowContext<Object> child = ScopedContexts.child(
                parent, null, List.of(), List.of("user.input", "doc.name"));

        assertEquals("<script>alert()</script>", child.getAttribute("user.input"));
        assertTrue(child.isUntrusted("user.input"));
        assertEquals("lease.pdf", child.getAttribute("doc.name"));
        assertFalse(child.isUntrusted("doc.name"));
    }

    @Test
    void absentAttributesAreNotForgedOnChild() {
        FlowContext<Object> parent = new FlowContext<>(null);
        FlowContext<Object> child = ScopedContexts.child(
                parent, null, List.of(), List.of("missing"));
        assertNull(child.getAttribute("missing"));
    }

    @Test
    void nullParentYieldsEmptyChildWithRequestedScopes() {
        FlowContext<Object> child = ScopedContexts.child(null, List.of("read"), List.of());
        assertEquals(List.of("read"), child.get(FlowContextKeys.ACTOR_SCOPES));
        assertNull(child.get(FlowContextKeys.TENANT_ID));
    }
}
