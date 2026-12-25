package com.easyflow.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Holds the shared Micrometer {@link MeterRegistry} for EasyFlow metrics.
 *
 * <p>Spring Boot applications auto-configure a {@link MeterRegistry} bean;
 * this holder provides a default registry for standalone/library usage and
 * can be replaced with the Spring-managed registry via {@link #setRegistry(MeterRegistry)}.</p>
 */
public class EasyFlowMetrics {

    private static MeterRegistry registry = new SimpleMeterRegistry();

    private EasyFlowMetrics() {
    }

    public static MeterRegistry getRegistry() {
        return registry;
    }

    public static void setRegistry(MeterRegistry registry) {
        EasyFlowMetrics.registry = registry;
    }
}
