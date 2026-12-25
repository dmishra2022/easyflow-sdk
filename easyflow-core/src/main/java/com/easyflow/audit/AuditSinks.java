package com.easyflow.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Static holder for the global {@link AuditSink}.
 *
 * <p>Nodes and flows call {@link #emit(AuditEvent)} to publish events;
 * applications install a sink (typically a {@link CompositeAuditSink}
 * fed by the Spring Boot starter) through {@link #install(AuditSink)}.
 * The default is {@link AuditSink#NOOP} so unconfigured deployments
 * are silent rather than crashing.</p>
 */
public final class AuditSinks {
    private static final Logger log = LoggerFactory.getLogger(AuditSinks.class);

    private static volatile AuditSink current = AuditSink.NOOP;

    private AuditSinks() {}

    /** Replace the global sink. Pass {@code null} to reset to NOOP. */
    public static void install(AuditSink sink) {
        current = sink != null ? sink : AuditSink.NOOP;
    }

    /** Current global sink. Never {@code null}. */
    public static AuditSink current() { return current; }

    /** Emit an event. Never throws. */
    public static void emit(AuditEvent event) {
        if (event == null) return;
        try {
            current.onEvent(event);
        } catch (Throwable t) {
            log.warn("Audit sink threw on event {}", event.type(), t);
        }
    }
}
