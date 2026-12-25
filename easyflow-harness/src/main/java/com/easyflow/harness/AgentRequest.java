package com.easyflow.harness;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * One invocation of an {@link AgentHarness}. Immutable and safe to share
 * across runs.
 *
 * <p>Build with {@link #of(String)} and the fluent setters. Identity
 * fields (actor, scopes, tenant, correlation, case, session) feed the
 * standard {@code FlowContextKeys}; trusted / untrusted attributes feed
 * {@link com.easyflow.core.FlowContext#setAttribute} and
 * {@link com.easyflow.core.FlowContext#setAttributeUntrusted} respectively
 * so taint tracking and tool-trust checks work the same way inside the
 * harness as they do in hand-written flows.</p>
 */
public final class AgentRequest {

    private final String input;
    private final String actorId;
    private final List<String> actorScopes;
    private final String tenantId;
    private final String correlationId;
    private final String caseId;
    private final String sessionId;
    private final Long budgetCentsOverride;
    private final Map<String, Object> trustedAttributes;
    private final Map<String, Object> untrustedAttributes;

    private AgentRequest(Builder b) {
        this.input = b.input;
        this.actorId = b.actorId;
        this.actorScopes = b.actorScopes != null ? List.copyOf(b.actorScopes) : List.of();
        this.tenantId = b.tenantId;
        this.correlationId = b.correlationId;
        this.caseId = b.caseId;
        this.sessionId = b.sessionId;
        this.budgetCentsOverride = b.budgetCentsOverride;
        this.trustedAttributes = Map.copyOf(b.trustedAttributes);
        this.untrustedAttributes = Map.copyOf(b.untrustedAttributes);
    }

    public static Builder of(String input) {
        return new Builder(Objects.requireNonNull(input, "input"));
    }

    public String input() { return input; }
    public String actorId() { return actorId; }
    public List<String> actorScopes() { return actorScopes; }
    public String tenantId() { return tenantId; }
    public String correlationId() { return correlationId; }
    public String caseId() { return caseId; }
    public String sessionId() { return sessionId; }
    public Long budgetCentsOverride() { return budgetCentsOverride; }
    public Map<String, Object> trustedAttributes() { return trustedAttributes; }
    public Map<String, Object> untrustedAttributes() { return untrustedAttributes; }

    /** Convenience — short-circuit when no customisation is needed. */
    public static AgentRequest just(String input) {
        return of(input).build();
    }

    public static final class Builder {
        private final String input;
        private String actorId;
        private List<String> actorScopes;
        private String tenantId;
        private String correlationId;
        private String caseId;
        private String sessionId;
        private Long budgetCentsOverride;
        private final Map<String, Object> trustedAttributes = new LinkedHashMap<>();
        private final Map<String, Object> untrustedAttributes = new LinkedHashMap<>();

        private Builder(String input) { this.input = input; }

        public Builder actor(String id, List<String> scopes) {
            this.actorId = id;
            this.actorScopes = scopes;
            return this;
        }

        public Builder actor(String id) { this.actorId = id; return this; }
        public Builder tenant(String id) { this.tenantId = id; return this; }
        public Builder correlation(String id) { this.correlationId = id; return this; }
        public Builder caseId(String id) { this.caseId = id; return this; }
        public Builder session(String id) { this.sessionId = id; return this; }

        public Builder budgetOverride(long cents) { this.budgetCentsOverride = cents; return this; }

        public Builder trusted(String key, Object value) {
            if (key != null) trustedAttributes.put(key, value);
            return this;
        }

        public Builder untrusted(String key, Object value) {
            if (key != null) untrustedAttributes.put(key, value);
            return this;
        }

        public Builder customize(Consumer<Builder> hook) {
            if (hook != null) hook.accept(this);
            return this;
        }

        public AgentRequest build() { return new AgentRequest(this); }
    }
}
