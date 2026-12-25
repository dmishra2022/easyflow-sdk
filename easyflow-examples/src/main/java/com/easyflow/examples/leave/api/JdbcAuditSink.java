package com.easyflow.examples.leave.api;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSink;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes every {@link AuditEvent} the SDK emits to {@code leave_audit_event}
 * so the audit endpoint can return a flow's timeline after a restart.
 *
 * <p>Registered as a Spring bean so
 * {@link com.easyflow.boot.EasyFlowAutoConfiguration#wireAuditSinks()}
 * installs it as the global sink.</p>
 */
@Component
public class JdbcAuditSink implements AuditSink {

    private static final Logger log = LoggerFactory.getLogger(JdbcAuditSink.class);
    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS);

    public JdbcAuditSink(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void onEvent(AuditEvent event) {
        if (event == null) return;
        try {
            jdbc.update("""
                    INSERT INTO leave_audit_event (event_id, type, occurred_at, flow_id, node_name, actor_id,
                        tenant_id, correlation_id, case_id, payload_json) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    event.id(), event.type(), event.timestamp().atOffset(ZoneOffset.UTC), event.flowId(),
                    event.nodeName(), event.actorId(), event.tenantId(), event.correlationId(), event.caseId(),
                    payloadJson(event.payload()));
        } catch (DataAccessException e) {
            // A failed audit write must not fail the flow step that emitted it.
            log.error("could not store audit event {} for flow {}: {}", event.type(), event.flowId(), e.getMessage());
        }
    }

    /** Timeline for a flow, oldest first. Empty if the id is unknown. */
    public List<AuditEvent> eventsFor(String flowId) {
        return jdbc.query("SELECT * FROM leave_audit_event WHERE flow_id = ? ORDER BY seq", (rs, i) ->
                AuditEvent.builder(rs.getString("type"))
                        .id(rs.getString("event_id"))
                        .timestamp(rs.getObject("occurred_at", OffsetDateTime.class).toInstant())
                        .flowId(rs.getString("flow_id"))
                        .nodeName(rs.getString("node_name"))
                        .actorId(rs.getString("actor_id"))
                        .tenantId(rs.getString("tenant_id"))
                        .correlationId(rs.getString("correlation_id"))
                        .caseId(rs.getString("case_id"))
                        .payload(readPayload(rs.getString("payload_json")))
                        .build(), flowId);
    }

    public int clear() {
        return jdbc.update("DELETE FROM leave_audit_event");
    }

    private String payloadJson(Map<String, Object> payload) {
        try {
            return json.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            Map<String, Object> printable = new LinkedHashMap<>();
            payload.forEach((k, v) -> printable.put(k, v == null ? null : String.valueOf(v)));
            try {
                return json.writeValueAsString(printable);
            } catch (JsonProcessingException again) {
                return "{}";
            }
        }
    }

    private Map<String, Object> readPayload(String text) {
        try {
            return json.readValue(text, MAP);
        } catch (JsonProcessingException e) {
            return Map.of("unreadable", text);
        }
    }
}
