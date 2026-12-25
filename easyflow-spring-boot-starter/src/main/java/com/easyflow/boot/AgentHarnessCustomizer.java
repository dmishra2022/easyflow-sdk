package com.easyflow.boot;

import com.easyflow.harness.AgentHarness;

/**
 * Callback interface Spring Boot users implement to customise every
 * {@link AgentHarness} built via the
 * {@link EasyFlowHarnessAutoConfiguration}-managed
 * {@link com.easyflow.harness.AgentHarness.Builder} pipeline — attach
 * extra hooks, swap in a context policy, pin an autonomy policy, etc.
 *
 * <p>Any number of customizers may be published as beans; they are
 * applied in Spring bean order.</p>
 *
 * <p>Example:</p>
 * <pre>
 *   &#064;Bean
 *   AgentHarnessCustomizer attachTenantHook(MeterRegistry registry) {
 *       return b -&gt; b.hook(new TenantMetricsHook(registry));
 *   }
 * </pre>
 */
@FunctionalInterface
public interface AgentHarnessCustomizer {

    void customize(AgentHarness.Builder builder);
}
