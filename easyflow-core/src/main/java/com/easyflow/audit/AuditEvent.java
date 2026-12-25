package com.easyflow.audit;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable record of something the SDK did or saw that may be relevant
 * for compliance, debugging, or decision reconstruction.
 *
 * <p>Event {@link #type types} follow a dotted-namespace convention:</p>
 * <ul>
 *   <li>{@code node.start} / {@code node.end} / {@code node.error} — emitted by every {@code Node}.</li>
 *   <li>{@code llm.prompt} / {@code llm.response} — emitted by {@code AgentNode}.</li>
 *   <li>{@code tool.call} / {@code tool.result} / {@code tool.error} — emitted by {@code ToolExecutorNode}.</li>
 *   <li>{@code approval.decision} — emitted by {@code ApprovalGateNode}.</li>
 *   <li>{@code flow.pause} / {@code flow.resume} — emitted by {@code PausableFlow}.</li>
 *   <li>{@code budget.exceeded}, {@code guardrail.block}, {@code taint.block} — safety events.</li>
 * </ul>
 *
 * <p>The {@link #payload payload} map is deliberately open-ended. Hashes
 * (and not raw content) should be used for prompts, LLM responses, and
 * tool arguments / results so sensitive data does not leak into audit
 * records. See {@code AuditPayloads.hash(...)}.</p>
 */
public final class AuditEvent {

    private final String id;
    private final String type;
    private final Instant timestamp;
    private final String flowId;
    private final String nodeName;
    private final String actorId;
    private final String tenantId;
    private final String correlationId;
    private final String caseId;
    private final Map<String, Object> payload;

    private AuditEvent(Builder b) {
        this.id = b.id != null ? b.id : UUID.randomUUID().toString();
        this.type = Objects.requireNonNull(b.type, "type");
        this.timestamp = b.timestamp != null ? b.timestamp : Instant.now();
        this.flowId = b.flowId;
        this.nodeName = b.nodeName;
        this.actorId = b.actorId;
        this.tenantId = b.tenantId;
        this.correlationId = b.correlationId;
        this.caseId = b.caseId;
        this.payload = b.payload != null
                ? Collections.unmodifiableMap(new LinkedHashMap<>(b.payload))
                : Collections.emptyMap();
    }

    public String id()               { return id; }
    public String type()             { return type; }
    public Instant timestamp()       { return timestamp; }
    public String flowId()           { return flowId; }
    public String nodeName()         { return nodeName; }
    public String actorId()          { return actorId; }
    public String tenantId()         { return tenantId; }
    public String correlationId()    { return correlationId; }
    public String caseId()           { return caseId; }
    public Map<String, Object> payload() { return payload; }

    public static Builder builder(String type) {
        Builder b = new Builder();
        b.type = type;
        return b;
    }

    @Override
    public String toString() {
        return "AuditEvent{type=" + type
                + ", flowId=" + flowId
                + ", node=" + nodeName
                + ", actor=" + actorId
                + ", tenant=" + tenantId
                + ", corr=" + correlationId
                + ", case=" + caseId
                + ", payload=" + payload + "}";
    }

    public static final class Builder {
        private String id;
        private String type;
        private Instant timestamp;
        private String flowId;
        private String nodeName;
        private String actorId;
        private String tenantId;
        private String correlationId;
        private String caseId;
        private Map<String, Object> payload;

        public Builder id(String v)             { this.id = v; return this; }
        public Builder timestamp(Instant v)     { this.timestamp = v; return this; }
        public Builder flowId(String v)         { this.flowId = v; return this; }
        public Builder nodeName(String v)       { this.nodeName = v; return this; }
        public Builder actorId(String v)        { this.actorId = v; return this; }
        public Builder tenantId(String v)       { this.tenantId = v; return this; }
        public Builder correlationId(String v)  { this.correlationId = v; return this; }
        public Builder caseId(String v)         { this.caseId = v; return this; }
        public Builder payload(Map<String, Object> v) { this.payload = v; return this; }
        public Builder put(String k, Object v) {
            if (payload == null) payload = new LinkedHashMap<>();
            payload.put(k, v);
            return this;
        }
        public AuditEvent build() { return new AuditEvent(this); }
    }
}
