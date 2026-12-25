package com.easyflow.boot;

import com.easyflow.audit.AuditSink;
import com.easyflow.audit.AuditSinks;
import com.easyflow.audit.CompositeAuditSink;
import com.easyflow.core.Flow;
import com.easyflow.core.Node;
import com.easyflow.observability.EasyFlowMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Auto-configuration for EasyFlow. Creates default beans for {@link Flow}
 * and binds the application's {@link MeterRegistry} into EasyFlow's metrics
 * bridge when the EasyFlow types are on the classpath.
 *
 * <p>To disable EasyFlow auto-configuration, set
 * {@code easyflow.enabled=false} in your application configuration. The
 * property defaults to {@code true}.</p>
 */
@Configuration
@ConditionalOnClass({Flow.class, Node.class})
@ConditionalOnProperty(prefix = "easyflow", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(EasyFlowProperties.class)
public class EasyFlowAutoConfiguration {

    private final EasyFlowProperties properties;
    private final ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final ObjectProvider<AuditSink> auditSinksProvider;

    public EasyFlowAutoConfiguration(EasyFlowProperties properties,
                                     ObjectProvider<MeterRegistry> meterRegistryProvider,
                                     ObjectProvider<AuditSink> auditSinksProvider) {
        this.properties = properties;
        this.meterRegistryProvider = meterRegistryProvider;
        this.auditSinksProvider = auditSinksProvider;
    }

    /**
     * Bind the Spring-managed {@link MeterRegistry} (if any) into EasyFlow's
     * static metrics bridge so node executions are recorded against the
     * application's registry instead of the fallback {@code SimpleMeterRegistry}.
     */
    @PostConstruct
    public void wireMeterRegistry() {
        MeterRegistry registry = meterRegistryProvider.getIfAvailable();
        if (registry != null) {
            EasyFlowMetrics.setRegistry(registry);
        }
    }

    /**
     * Collect every {@link AuditSink} bean exposed by the application into a
     * {@link CompositeAuditSink} and install it as the global sink via
     * {@link AuditSinks#install(AuditSink)}. Applications that need to react
     * to EasyFlow audit events (persistence, SIEM forwarding, compliance
     * archiving) only have to publish an {@code AuditSink} bean.
     *
     * <p>Uses {@link ObjectProvider#orderedStream()} so every
     * {@link AuditSink} bean is picked up (declaring an
     * {@code ObjectProvider<List<AuditSink>>} would only inject a single
     * bean of type {@code List<AuditSink>}, not a collection of
     * {@code AuditSink} beans — a subtle but real distinction).</p>
     */
    @PostConstruct
    public void wireAuditSinks() {
        List<AuditSink> sinks = auditSinksProvider.orderedStream().toList();
        if (!sinks.isEmpty()) {
            AuditSinks.install(new CompositeAuditSink(sinks));
        }
    }

    /**
     * Accessor for the resolved {@link EasyFlowProperties} bean.
     */
    public EasyFlowProperties getProperties() {
        return properties;
    }

    /**
     * Creates a default empty {@link Flow} bean. Users can customise it via
     * {@link com.easyflow.EasyFlow#flow()} or by defining their own
     * {@link Flow} bean.
     */
    @Bean
    @ConditionalOnMissingBean
    public Flow easyFlowFlow() {
        return new Flow();
    }

    /**
     * Exposes a {@link NodeDefaults} bean so applications can apply the
     * configured {@link EasyFlowProperties} defaults to nodes and flows
     * they build manually (timeouts, retries, max-steps).
     */
    @Bean
    @ConditionalOnMissingBean
    public NodeDefaults easyFlowNodeDefaults() {
        return new NodeDefaults(properties);
    }
}
