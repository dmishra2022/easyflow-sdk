package com.easyflow.boot;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSink;
import com.easyflow.audit.AuditSinks;
import com.easyflow.audit.CompositeAuditSink;
import com.easyflow.core.Flow;
import com.easyflow.observability.EasyFlowMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spring Boot auto-configuration smoke test. Verifies that:
 * <ul>
 *   <li>The {@link EasyFlowAutoConfiguration} activates by default.</li>
 *   <li>A default {@link Flow} bean is registered.</li>
 *   <li>Properties bind under the {@code easyflow} prefix.</li>
 *   <li>A user-supplied {@link MeterRegistry} replaces the fallback in
 *       {@link EasyFlowMetrics}.</li>
 *   <li>{@code easyflow.enabled=false} disables the configuration.</li>
 * </ul>
 */
class EasyFlowAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(EasyFlowAutoConfiguration.class));

    @Test
    void autoConfigurationActiveByDefault() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(EasyFlowAutoConfiguration.class);
            assertThat(context).hasSingleBean(Flow.class);
            assertThat(context).hasSingleBean(EasyFlowProperties.class);
        });
    }

    @Test
    void propertiesBindUnderEasyFlowPrefix() {
        contextRunner
                .withPropertyValues(
                        "easyflow.default-max-retries=7",
                        "easyflow.default-timeout-ms=1234")
                .run(context -> {
                    EasyFlowProperties props = context.getBean(EasyFlowProperties.class);
                    assertThat(props.getDefaultMaxRetries()).isEqualTo(7);
                    assertThat(props.getDefaultTimeoutMs()).isEqualTo(1234L);
                });
    }

    @Test
    void meterRegistryIsWiredIntoEasyFlowMetrics() {
        MeterRegistry userRegistry = new SimpleMeterRegistry();
        contextRunner
                .withBean(MeterRegistry.class, () -> userRegistry)
                .run(context -> assertThat(EasyFlowMetrics.getRegistry()).isSameAs(userRegistry));
    }

    @Test
    void disabledWhenPropertyIsFalse() {
        contextRunner
                .withPropertyValues("easyflow.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(EasyFlowAutoConfiguration.class);
                    assertThat(context).doesNotHaveBean(Flow.class);
                });
    }

    @Test
    void userDefinedFlowIsNotOverridden() {
        contextRunner
                .withUserConfiguration(UserFlowConfig.class)
                .run(context -> {
                    Flow flow = context.getBean(Flow.class);
                    assertThat(flow.getStartNode()).isNull(); // the user's flow is empty but is the one used
                    assertThat(context.getBeansOfType(Flow.class)).hasSize(1);
                });
    }

    @Configuration
    static class UserFlowConfig {
        @Bean
        Flow myFlow() {
            return new Flow();
        }
    }

    /**
     * Regression test for the subtle {@code ObjectProvider<List<T>>} vs
     * {@code ObjectProvider<T>.orderedStream()} distinction. Every
     * published {@link AuditSink} bean must be collected into the
     * global {@link CompositeAuditSink}, so events emitted via
     * {@link AuditSinks#emit(AuditEvent)} land on each sink.
     */
    @Test
    void auditSinkBeansAreCollectedIntoCompositeSink() {
        contextRunner
                .withUserConfiguration(TwoAuditSinksConfig.class)
                .run(context -> {
                    assertThat(context.getBeansOfType(AuditSink.class)).hasSize(2);
                    RecordingSink first = context.getBean("firstSink", RecordingSink.class);
                    RecordingSink second = context.getBean("secondSink", RecordingSink.class);

                    AuditSink previous = AuditSinks.current();
                    try {
                        AuditSinks.emit(AuditEvent.builder("test.event").build());
                        assertThat(first.events).hasSize(1);
                        assertThat(second.events).hasSize(1);
                    } finally {
                        AuditSinks.install(previous);
                    }
                });
    }

    @Configuration
    static class TwoAuditSinksConfig {
        @Bean RecordingSink firstSink() { return new RecordingSink(); }
        @Bean RecordingSink secondSink() { return new RecordingSink(); }
    }

    static class RecordingSink implements AuditSink {
        final List<AuditEvent> events = new ArrayList<>();
        @Override public void onEvent(AuditEvent event) { events.add(event); }
    }
}
