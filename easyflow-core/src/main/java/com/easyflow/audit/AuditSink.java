package com.easyflow.audit;

/**
 * Sink for {@link AuditEvent}s emitted by EasyFlow nodes and flows.
 *
 * <p>Implementations are called synchronously on the node / flow thread.
 * They MUST be fast and non-blocking; any batching, buffering, or remote
 * persistence should happen inside the sink via its own executor so a
 * slow sink cannot stall a flow run.</p>
 *
 * <p>Implementations MUST NOT throw. Any exception they raise will be
 * swallowed by {@code AuditSinks} after a logged warning so a broken
 * audit sink can never fail business logic.</p>
 *
 * <p>Register sinks either through dependency injection (e.g. the Spring
 * Boot starter picks up every {@code AuditSink} bean) or by programmatic
 * installation on {@link AuditSinks#install(AuditSink)}.</p>
 */
@FunctionalInterface
public interface AuditSink {

    /** No-op sink. */
    AuditSink NOOP = event -> {};

    void onEvent(AuditEvent event);
}
