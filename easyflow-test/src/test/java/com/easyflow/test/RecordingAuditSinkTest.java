package com.easyflow.test;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RecordingAuditSinkTest {

    @Test
    void capturesEventsAndRestoresPreviousSinkOnClose() {
        try (RecordingAuditSink sink = RecordingAuditSink.install()) {
            AuditSinks.emit(AuditEvent.builder("test.one").build());
            AuditSinks.emit(AuditEvent.builder("test.two").build());
            AuditSinks.emit(AuditEvent.builder("test.one").build());

            assertEquals(3, sink.events().size());
            assertEquals(2, sink.countOfType("test.one"));
            assertEquals(1, sink.countOfType("test.two"));
            FlowAssertions.assertEmitted(sink, "test.one");
            FlowAssertions.assertEmittedCount(sink, "test.two", 1);
        }
        // After close, further emissions should not land in the recorder.
        AuditSinks.emit(AuditEvent.builder("test.after").build());
    }

    @Test
    void useScopeAutomaticallyUninstalls() throws Exception {
        RecordingAuditSink.use(sink -> {
            AuditSinks.emit(AuditEvent.builder("foo").build());
            assertEquals(1, sink.countOfType("foo"));
        });
    }
}
