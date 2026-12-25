package com.easyflow.test;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSink;
import com.easyflow.audit.AuditSinks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * In-memory {@link AuditSink} that keeps every event it receives so tests
 * can assert on observable side effects of a flow run.
 *
 * <p>Install via {@link #install()} in a {@code @BeforeEach} block and
 * reset the global sink with {@link #uninstall()} afterwards; see
 * {@link #use(AuditSinkAction)} for a safer try-with-resources style
 * usage.</p>
 */
public final class RecordingAuditSink implements AuditSink, AutoCloseable {

    private final List<AuditEvent> events = new CopyOnWriteArrayList<>();
    private final AuditSink previous;

    public RecordingAuditSink() {
        this.previous = AuditSinks.current();
        AuditSinks.install(this);
    }

    public static RecordingAuditSink install() { return new RecordingAuditSink(); }

    public void uninstall() {
        AuditSinks.install(previous);
    }

    /** Pattern-friendly API for try-with-resources. */
    @Override public void close() { uninstall(); }

    @Override public void onEvent(AuditEvent event) { events.add(event); }

    public List<AuditEvent> events() {
        return Collections.unmodifiableList(new ArrayList<>(events));
    }

    public List<AuditEvent> eventsOfType(String type) {
        List<AuditEvent> out = new ArrayList<>();
        for (AuditEvent e : events) if (type.equals(e.type())) out.add(e);
        return out;
    }

    public List<AuditEvent> matching(Predicate<AuditEvent> filter) {
        List<AuditEvent> out = new ArrayList<>();
        for (AuditEvent e : events) if (filter.test(e)) out.add(e);
        return out;
    }

    public int countOfType(String type) { return eventsOfType(type).size(); }

    public void clear() { events.clear(); }

    /** Scoped block that installs the sink, invokes {@code action}, and restores the previous sink. */
    public static void use(AuditSinkAction action) throws Exception {
        try (RecordingAuditSink sink = new RecordingAuditSink()) {
            action.run(sink);
        }
    }

    @FunctionalInterface
    public interface AuditSinkAction {
        void run(RecordingAuditSink sink) throws Exception;
    }
}
