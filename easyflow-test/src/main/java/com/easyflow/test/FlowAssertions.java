package com.easyflow.test;

import com.easyflow.audit.AuditEvent;
import com.easyflow.core.FlowContext;

import java.util.List;
import java.util.Objects;

/**
 * Assertion helpers for EasyFlow tests. Keep them small and composable so
 * they are easy to reach for from any JUnit stack.
 */
public final class FlowAssertions {

    private FlowAssertions() {}

    /** Fail unless the attribute slot {@code key} is present. */
    public static void assertHasAttribute(FlowContext<?> shared, String key) {
        if (shared == null || !shared.hasAttribute(key)) {
            throw new AssertionError("Expected shared context to carry attribute '" + key + "'");
        }
    }

    /** Fail unless the attribute slot {@code key} equals {@code expected}. */
    public static void assertAttributeEquals(FlowContext<?> shared, String key, Object expected) {
        Object actual = shared != null ? shared.getAttribute(key) : null;
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(
                    "attribute '" + key + "' expected " + expected + " but was " + actual);
        }
    }

    /** Fail unless the sink contains at least one event of {@code type}. */
    public static void assertEmitted(RecordingAuditSink sink, String type) {
        if (sink.countOfType(type) == 0) {
            throw new AssertionError("Expected an audit event of type '" + type
                    + "'; got " + typeSummary(sink.events()));
        }
    }

    /** Fail unless the sink contains exactly {@code count} events of {@code type}. */
    public static void assertEmittedCount(RecordingAuditSink sink, String type, int count) {
        int actual = sink.countOfType(type);
        if (actual != count) {
            throw new AssertionError("Expected " + count + " events of type '" + type
                    + "' but got " + actual + "; summary=" + typeSummary(sink.events()));
        }
    }

    /** Fail unless the sink contains at least one tool.call for {@code toolName}. */
    public static void assertToolCalled(RecordingAuditSink sink, String toolName) {
        boolean seen = sink.matching(e -> "tool.call".equals(e.type())
                        && toolName.equals(e.payload().get("tool")))
                .size() > 0;
        if (!seen) {
            throw new AssertionError("Expected a tool.call for '" + toolName
                    + "'; got " + typeSummary(sink.events()));
        }
    }

    private static String typeSummary(List<AuditEvent> events) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < events.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(events.get(i).type());
        }
        return sb.append(']').toString();
    }
}
