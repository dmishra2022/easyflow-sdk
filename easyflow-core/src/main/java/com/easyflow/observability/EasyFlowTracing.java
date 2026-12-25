package com.easyflow.observability;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;

/**
 * Holds the OpenTelemetry {@link Tracer} used by EasyFlow for distributed
 * tracing of node executions.
 *
 * <p>Use {@link #getTracer()} to obtain a tracer and create spans around
 * node execution. The tracer name is {@code com.easyflow}.</p>
 */
public class EasyFlowTracing {

    public static final String TRACER_NAME = "com.easyflow";

    private EasyFlowTracing() {
    }

    public static Tracer getTracer() {
        return GlobalOpenTelemetry.getTracer(TRACER_NAME);
    }

    /**
     * Convenience helper to end a span with an outcome.
     */
    public static void endSpan(Span span, Throwable error) {
        if (error != null) {
            span.recordException(error);
            span.setStatus(StatusCode.ERROR, error.getMessage());
        }
        span.end();
    }
}
