package com.easyflow.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlowContextKeyTest {

    private static final FlowContextKey<String> NAME =
            FlowContextKey.of("user.name");
    private static final FlowContextKey<Integer> AGE =
            FlowContextKey.of("user.age");

    @Test
    void putAndGetTyped() {
        FlowContext<Object> ctx = new FlowContext<>(null);
        ctx.put(NAME, "ada");
        ctx.put(AGE, 36);

        assertEquals("ada", ctx.get(NAME));
        assertEquals(36, ctx.get(AGE));
        assertTrue(ctx.has(NAME));
        assertTrue(ctx.has(AGE));
    }

    @Test
    void getWithDefaultWhenAbsent() {
        FlowContext<Object> ctx = new FlowContext<>(null);
        assertEquals("anon", ctx.get(NAME, "anon"));
        assertNull(ctx.get(NAME));
    }

    @Test
    void removeByKey() {
        FlowContext<Object> ctx = new FlowContext<>(null);
        ctx.put(NAME, "ada");
        assertTrue(ctx.has(NAME));
        ctx.remove(NAME);
        assertFalse(ctx.has(NAME));
    }

    @Test
    void typedAndStringAccessShareTheSameSlot() {
        FlowContext<Object> ctx = new FlowContext<>(null);
        ctx.put(NAME, "ada");
        // Legacy string-based access must see the same value
        assertEquals("ada", ctx.getAttribute("user.name"));

        ctx.setAttribute("user.name", "grace");
        assertEquals("grace", ctx.get(NAME));
    }

    @Test
    void keysWithSameNameAreEqual() {
        FlowContextKey<String> a = FlowContextKey.of("x");
        FlowContextKey<Integer> b = FlowContextKey.of("x");
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }
}
