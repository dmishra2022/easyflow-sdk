package com.easyflow.boot;

import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.runtime.HarnessRuntime;
import com.easyflow.persistence.FlowPersistence;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Boot auto-configuration for the agent harness. Activated when
 * {@link AgentHarness} is on the classpath and
 * {@code easyflow.harness.enabled=true} (the default).
 *
 * <p>Creates:</p>
 * <ul>
 *   <li>a {@link HarnessRuntime} bean wired to the application's
 *       optional {@link FlowPersistence} with
 *       {@code rollbackOnError} driven by
 *       {@link EasyFlowProperties.Harness#isRollbackOnError()};</li>
 *   <li>a {@link HarnessMetricsHook} bean (only when a
 *       {@link MeterRegistry} is on the context) as a default
 *       {@link AgentHarnessCustomizer} that stamps tenant / agent tags
 *       on every per-turn counter.</li>
 * </ul>
 *
 * <p>Users wire in their own {@link AgentHarnessCustomizer} beans and
 * call {@link #applyCustomizers(AgentHarness.Builder)} (or use the
 * supplied {@code harnessBuilderHelper()} bean) to bake them into their
 * own {@link AgentHarness} builders.</p>
 */
@Configuration
@ConditionalOnClass({AgentHarness.class, HarnessRuntime.class})
@ConditionalOnProperty(prefix = "easyflow.harness", name = "enabled",
        havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(EasyFlowProperties.class)
@AutoConfigureAfter(EasyFlowAutoConfiguration.class)
public class EasyFlowHarnessAutoConfiguration {

    private final EasyFlowProperties properties;
    private final ObjectProvider<AgentHarnessCustomizer> customizerProvider;

    public EasyFlowHarnessAutoConfiguration(
            EasyFlowProperties properties,
            ObjectProvider<AgentHarnessCustomizer> customizerProvider) {
        this.properties = properties;
        // IMPORTANT: do NOT eagerly resolve customizers in the constructor.
        // This config contributes an AgentHarnessCustomizer bean of its
        // own (the metrics hook), so resolving the bag eagerly here would
        // create a self-referential cycle. The provider is streamed
        // lazily inside applyCustomizers / helper#apply, by which time
        // the whole bag — including our own metrics bean — is ready.
        this.customizerProvider = customizerProvider;
    }

    /**
     * Shared {@link HarnessRuntime} bean. Uses the application's
     * {@link FlowPersistence} (if any) so paused-at-approval snapshots
     * are durable, and honours
     * {@link EasyFlowProperties.Harness#isRollbackOnError()}.
     */
    @Bean
    @ConditionalOnMissingBean
    public HarnessRuntime harnessRuntime(ObjectProvider<FlowPersistence> persistenceProvider) {
        var builder = HarnessRuntime.builder()
                .rollbackOnError(properties.getHarness().isRollbackOnError());
        FlowPersistence p = persistenceProvider.getIfAvailable();
        if (p != null) builder.persistence(p);
        return builder.build();
    }

    /**
     * Default metrics hook that stamps tenant / agent tags onto
     * per-turn counters. Registered as an
     * {@link AgentHarnessCustomizer} so every harness built through the
     * starter picks it up automatically.
     */
    @Bean
    @ConditionalOnMissingBean(name = "harnessMetricsCustomizer")
    @ConditionalOnClass(MeterRegistry.class)
    public AgentHarnessCustomizer harnessMetricsCustomizer(
            ObjectProvider<MeterRegistry> registryProvider) {
        return builder -> {
            MeterRegistry registry = registryProvider.getIfAvailable();
            if (registry == null) return;
            builder.hook(new HarnessMetricsHook(registry,
                    properties.getHarness().getMetrics()));
        };
    }

    /**
     * Helper that applies every registered {@link AgentHarnessCustomizer}
     * (in bean order) and the configured {@link EasyFlowProperties.Harness#getDefaultLimits()
     * default limits} to a caller-supplied builder.
     *
     * <p>Exposed as a bean so apps can inject it directly in their own
     * {@code @Bean AgentHarness} factory methods:</p>
     * <pre>
     *   &#064;Bean
     *   AgentHarness myAgent(ChatClient cc, HarnessBuilderHelper helper) {
     *       var b = AgentHarness.builder(cc).name("ops");
     *       helper.apply(b);
     *       return b.build();
     *   }
     * </pre>
     */
    @Bean
    @ConditionalOnMissingBean
    public HarnessBuilderHelper harnessBuilderHelper() {
        return new HarnessBuilderHelper(properties, customizerProvider);
    }

    /**
     * Apply registered {@link AgentHarnessCustomizer}s to a builder
     * without the helper indirection. Used by tests and by the
     * convenience {@link HarnessBuilderHelper}.
     */
    public void applyCustomizers(AgentHarness.Builder builder) {
        customizerProvider.orderedStream().forEach(c -> c.customize(builder));
    }

    /**
     * Convenience bean that applies default limits + all registered
     * customizers to any caller-supplied {@link AgentHarness.Builder}.
     * See the javadoc on
     * {@link EasyFlowHarnessAutoConfiguration#harnessBuilderHelper()}.
     */
    public static final class HarnessBuilderHelper {
        private final EasyFlowProperties properties;
        private final ObjectProvider<AgentHarnessCustomizer> customizerProvider;

        HarnessBuilderHelper(EasyFlowProperties properties,
                             ObjectProvider<AgentHarnessCustomizer> customizerProvider) {
            this.properties = properties;
            this.customizerProvider = customizerProvider;
        }

        public AgentHarness.Builder apply(AgentHarness.Builder builder) {
            applyDefaultLimits(builder);
            applyDefaultBudget(builder);
            // Resolve lazily so the metrics customizer (also published by
            // this config) is included without triggering a self-referential
            // bean cycle at startup.
            customizerProvider.orderedStream().forEach(c -> c.customize(builder));
            return builder;
        }

        private void applyDefaultLimits(AgentHarness.Builder builder) {
            var dl = properties.getHarness().getDefaultLimits();
            builder.limits(com.easyflow.harness.Limits.builder()
                    .maxTurns(dl.getMaxTurns())
                    .maxToolCalls(dl.getMaxToolCalls())
                    .maxConsecutiveToolErrors(dl.getMaxConsecutiveToolErrors())
                    .timeout(dl.getTimeout())
                    .maxDelegationDepth(dl.getMaxDelegationDepth())
                    .build());
        }

        private void applyDefaultBudget(AgentHarness.Builder builder) {
            long cents = properties.getHarness().getDefaultBudgetCents();
            if (cents > 0) {
                builder.budget(com.easyflow.harness.Budget.uncostedCap(cents));
            }
        }

        /** Introspect the configured default limits (used by tests). */
        public EasyFlowProperties.HarnessLimits defaultLimits() {
            return properties.getHarness().getDefaultLimits();
        }
    }
}
