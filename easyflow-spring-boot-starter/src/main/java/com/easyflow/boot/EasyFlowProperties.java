package com.easyflow.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Configuration properties for EasyFlow. Prefix: {@code easyflow}.
 *
 * <p>Example {@code application.yml}:</p>
 * <pre>
 *   easyflow:
 *     enabled: true
 *     default-timeout-ms: 5000
 *     default-max-retries: 3
 *     harness:
 *       enabled: true
 *       rollback-on-error: true
 *       default-limits:
 *         max-turns: 8
 *         max-tool-calls: 40
 *         max-consecutive-tool-errors: 3
 *         timeout: 2m
 *         max-delegation-depth: 3
 *       default-budget-cents: 500
 *       metrics:
 *         tag-tenant: true
 *         tag-agent: true
 * </pre>
 */
@ConfigurationProperties(prefix = "easyflow")
public class EasyFlowProperties {

    private boolean enabled = true;
    private long defaultTimeoutMs = 5000;
    private int defaultMaxRetries = 3;
    private long defaultBackoffBaseMs = 100;
    private long defaultMaxBackoffMs = 30000;

    /**
     * Soft default Flow step limit applied when
     * {@link com.easyflow.core.Flow#setMaxSteps(int)} has not been
     * configured explicitly. {@code 0} disables the auto-applied guard
     * (the class-level 10,000 default still applies).
     */
    private int defaultMaxSteps = 10_000;

    @NestedConfigurationProperty
    private final Harness harness = new Harness();

    public boolean isEnabled()                     { return enabled; }
    public void setEnabled(boolean enabled)        { this.enabled = enabled; }

    public long getDefaultTimeoutMs()              { return defaultTimeoutMs; }
    public void setDefaultTimeoutMs(long v)        { this.defaultTimeoutMs = v; }

    public int getDefaultMaxRetries()              { return defaultMaxRetries; }
    public void setDefaultMaxRetries(int v)        { this.defaultMaxRetries = v; }

    public long getDefaultBackoffBaseMs()          { return defaultBackoffBaseMs; }
    public void setDefaultBackoffBaseMs(long v)    { this.defaultBackoffBaseMs = v; }

    public long getDefaultMaxBackoffMs()           { return defaultMaxBackoffMs; }
    public void setDefaultMaxBackoffMs(long v)     { this.defaultMaxBackoffMs = v; }

    public int getDefaultMaxSteps()                { return defaultMaxSteps; }
    public void setDefaultMaxSteps(int v)          { this.defaultMaxSteps = v; }

    public Harness getHarness()                    { return harness; }

    /* =====================================================================
     * Nested: harness
     * ===================================================================== */

    /** {@code easyflow.harness.*} configuration group. */
    public static class Harness {

        /** Master switch for the {@code HarnessRuntime} bean. */
        private boolean enabled = true;

        /** Run compensation stack on {@code StopReason.ERROR}. Default: true. */
        private boolean rollbackOnError = true;

        /**
         * Default per-request budget in cents applied when a harness
         * run has none. {@code 0} disables the default.
         */
        private long defaultBudgetCents;

        @NestedConfigurationProperty
        private final HarnessLimits defaultLimits = new HarnessLimits();

        @NestedConfigurationProperty
        private final HarnessMetrics metrics = new HarnessMetrics();

        public boolean isEnabled()                 { return enabled; }
        public void setEnabled(boolean v)          { this.enabled = v; }

        public boolean isRollbackOnError()         { return rollbackOnError; }
        public void setRollbackOnError(boolean v)  { this.rollbackOnError = v; }

        public long getDefaultBudgetCents()        { return defaultBudgetCents; }
        public void setDefaultBudgetCents(long v)  { this.defaultBudgetCents = v; }

        public HarnessLimits getDefaultLimits()    { return defaultLimits; }
        public HarnessMetrics getMetrics()         { return metrics; }
    }

    /** {@code easyflow.harness.default-limits.*} — mirrors {@code com.easyflow.harness.Limits}. */
    public static class HarnessLimits {
        private int maxTurns = 8;
        private int maxToolCalls = 40;
        private int maxConsecutiveToolErrors = 3;
        private Duration timeout = Duration.ofMinutes(2);
        private int maxDelegationDepth = 3;

        public int getMaxTurns()                       { return maxTurns; }
        public void setMaxTurns(int v)                 { this.maxTurns = v; }

        public int getMaxToolCalls()                   { return maxToolCalls; }
        public void setMaxToolCalls(int v)             { this.maxToolCalls = v; }

        public int getMaxConsecutiveToolErrors()       { return maxConsecutiveToolErrors; }
        public void setMaxConsecutiveToolErrors(int v) { this.maxConsecutiveToolErrors = v; }

        public Duration getTimeout()                   { return timeout; }
        public void setTimeout(Duration v)             { this.timeout = v; }

        public int getMaxDelegationDepth()             { return maxDelegationDepth; }
        public void setMaxDelegationDepth(int v)       { this.maxDelegationDepth = v; }
    }

    /** {@code easyflow.harness.metrics.*} — which identity tags to add to agent metrics. */
    public static class HarnessMetrics {
        private boolean tagTenant = true;
        private boolean tagAgent = true;
        private final List<String> additionalTagKeys = new ArrayList<>();

        public boolean isTagTenant()                   { return tagTenant; }
        public void setTagTenant(boolean v)            { this.tagTenant = v; }

        public boolean isTagAgent()                    { return tagAgent; }
        public void setTagAgent(boolean v)             { this.tagAgent = v; }

        public List<String> getAdditionalTagKeys()     { return additionalTagKeys; }
    }
}
