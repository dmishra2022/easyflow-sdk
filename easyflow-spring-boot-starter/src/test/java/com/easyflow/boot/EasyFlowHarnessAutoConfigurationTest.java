package com.easyflow.boot;

import com.easyflow.core.Flow;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.runtime.HarnessRuntime;
import com.easyflow.persistence.FlowPersistence;
import com.easyflow.persistence.InMemoryFlowPersistence;
import com.easyflow.test.FakeChatClient;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class EasyFlowHarnessAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    EasyFlowAutoConfiguration.class,
                    EasyFlowHarnessAutoConfiguration.class));

    @Test
    void autoConfigurationActive_whenHarnessIsOnClasspath() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(HarnessRuntime.class);
            assertThat(context).hasSingleBean(
                    EasyFlowHarnessAutoConfiguration.HarnessBuilderHelper.class);
        });
    }

    @Test
    void harnessProperties_bindUnderEasyFlowHarnessPrefix() {
        runner.withPropertyValues(
                        "easyflow.harness.default-limits.max-turns=5",
                        "easyflow.harness.default-limits.max-tool-calls=12",
                        "easyflow.harness.default-budget-cents=250",
                        "easyflow.harness.rollback-on-error=false")
                .run(context -> {
                    EasyFlowProperties props = context.getBean(EasyFlowProperties.class);
                    assertThat(props.getHarness().isRollbackOnError()).isFalse();
                    assertThat(props.getHarness().getDefaultLimits().getMaxTurns()).isEqualTo(5);
                    assertThat(props.getHarness().getDefaultLimits().getMaxToolCalls()).isEqualTo(12);
                    assertThat(props.getHarness().getDefaultBudgetCents()).isEqualTo(250L);
                });
    }

    @Test
    void harnessRuntime_picksUpApplicationFlowPersistence() {
        runner.withUserConfiguration(PersistenceConfig.class).run(context -> {
            assertThat(context).hasSingleBean(HarnessRuntime.class);
            // Sanity: the runtime should accept a submission end-to-end.
            try (HarnessRuntime runtime = context.getBean(HarnessRuntime.class)) {
                AgentHarness h = AgentHarness.builder(
                                FakeChatClient.scripted(FakeChatClient.textResponse("ok")))
                        .name("boot-test")
                        .limits(com.easyflow.harness.Limits.builder().maxTurns(2).build())
                        .build();
                var run = runtime.submit(h, com.easyflow.harness.AgentRequest.just("hi"));
                var result = run.await(java.time.Duration.ofSeconds(5));
                assertThat(result.stopReason())
                        .isEqualTo(com.easyflow.harness.StopReason.COMPLETED);
            }
        });
    }

    @Test
    void helper_appliesDefaultLimitsAndCustomizers_toBuilder() {
        runner.withUserConfiguration(CustomizerConfig.class)
                .withPropertyValues(
                        "easyflow.harness.default-limits.max-turns=4",
                        "easyflow.harness.default-budget-cents=100")
                .run(context -> {
                    var helper = context.getBean(
                            EasyFlowHarnessAutoConfiguration.HarnessBuilderHelper.class);
                    assertThat(helper.defaultLimits().getMaxTurns()).isEqualTo(4);

                    AgentHarness.Builder b = AgentHarness.builder(
                            FakeChatClient.scripted(FakeChatClient.textResponse("ok")));
                    helper.apply(b);
                    AgentHarness built = b.build();
                    // The customiser attached a hook that increments a
                    // counter on every turn; after a run we expect it fired.
                    built.run("hi");
                    assertThat(CustomizerConfig.HOOK_INVOCATIONS.get()).isGreaterThan(0);
                });
    }

    @Test
    void metricsHook_isRegisteredAsCustomizer_whenMeterRegistryPresent() {
        runner.withBean(MeterRegistry.class, SimpleMeterRegistry::new).run(context -> {
            // Named bean lookup matches the auto-configured customiser.
            assertThat(context.getBeansOfType(AgentHarnessCustomizer.class))
                    .containsKey("harnessMetricsCustomizer");
        });
    }

    @Test
    void disabledWhenPropertyIsFalse() {
        runner.withPropertyValues("easyflow.harness.enabled=false").run(context -> {
            assertThat(context).doesNotHaveBean(EasyFlowHarnessAutoConfiguration.class);
            assertThat(context).doesNotHaveBean(HarnessRuntime.class);
        });
    }

    @Test
    void nodeDefaultsBean_isExposed_byCoreAutoConfig() {
        runner.run(context ->
                assertThat(context).hasSingleBean(NodeDefaults.class));
    }

    @Test
    void nodeDefaults_appliesMaxStepsToFlow() {
        runner.withPropertyValues("easyflow.default-max-steps=42").run(context -> {
            NodeDefaults defaults = context.getBean(NodeDefaults.class);
            Flow f = new Flow();
            // Fresh flow has Flow.DEFAULT_MAX_STEPS, which NodeDefaults replaces.
            defaults.apply(f);
            assertThat(f.getMaxSteps()).isEqualTo(42);
        });
    }

    /* ------------------------------------------------------------------ */

    @Configuration
    static class PersistenceConfig {
        @Bean FlowPersistence flowPersistence() { return new InMemoryFlowPersistence(); }
    }

    @Configuration
    static class CustomizerConfig {
        static final java.util.concurrent.atomic.AtomicInteger HOOK_INVOCATIONS =
                new java.util.concurrent.atomic.AtomicInteger();

        @Bean
        AgentHarnessCustomizer countingCustomizer() {
            return b -> b.hook(new com.easyflow.agent.hook.AgentHook() {
                @Override
                public void beforeModelCall(com.easyflow.agent.hook.ModelCallContext ctx) {
                    HOOK_INVOCATIONS.incrementAndGet();
                }
            });
        }
    }
}
