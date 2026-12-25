package com.easyflow.control;

import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKey;
import com.easyflow.core.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A node that waits for an external event to be delivered before the
 * flow can advance.
 *
 * <p>Two execution modes:</p>
 * <ul>
 *   <li><b>Inline</b> (default): {@link #exec(Void)} blocks on an internal
 *       {@link CompletableFuture} until {@link #deliver(Object)} is called
 *       from another thread. A timeout can be configured.</li>
 *   <li><b>Pause</b>: when the surrounding flow is a {@link PausableFlow}
 *       and {@link #isPreferPause()} is {@code true}, the node pauses the
 *       flow and records the event name on the shared context under
 *       {@link #WAITING_EVENT_KEY}. An external process can then call
 *       {@code PausableFlow.resumeAt(eventName, payload)} after the event
 *       arrives.</li>
 * </ul>
 *
 * <p>Routes: {@code "default"} after the event is received,
 * {@code "pause"} when the flow was asked to pause, {@code "timeout"}
 * when the inline wait expired.</p>
 */
public class EventWaitNode extends Node<Void, String> {
    private static final Logger log = LoggerFactory.getLogger(EventWaitNode.class);

    /** Name of the event the flow is currently waiting for. */
    public static final FlowContextKey<String> WAITING_EVENT_KEY =
            FlowContextKey.of("easyflow.waitingEvent");

    /** Payload slot populated when an external event is delivered. */
    public static final FlowContextKey<Object> EVENT_PAYLOAD_KEY =
            FlowContextKey.of("easyflow.eventPayload");

    private final String eventName;
    private final CompletableFuture<Object> payloadFuture = new CompletableFuture<>();
    private long timeoutMillis = 0;
    private boolean preferPause = true;

    public EventWaitNode(String eventName) {
        super(1, 0);
        this.eventName = eventName;
        setName("EventWait[" + eventName + "]");
    }

    public String getEventName() { return eventName; }

    public long getTimeoutMillis() { return timeoutMillis; }

    public EventWaitNode setTimeoutMillis(long timeoutMillis) {
        this.timeoutMillis = timeoutMillis;
        return this;
    }

    public boolean isPreferPause() { return preferPause; }

    public EventWaitNode setPreferPause(boolean preferPause) {
        this.preferPause = preferPause;
        return this;
    }

    /**
     * Deliver the event payload from an external thread. Unblocks a node
     * currently in inline wait mode. Does nothing if already completed.
     */
    public void deliver(Object payload) {
        payloadFuture.complete(payload);
    }

    @Override public Void prep(FlowContext<?> shared) { return null; }

    @Override
    public String exec(Void prepRes) throws Exception {
        FlowContext<?> shared = currentShared();
        if (shared != null) {
            shared.put(WAITING_EVENT_KEY, eventName);
        }

        PausableFlow pf = preferPause ? PausableFlowContext.current() : null;
        if (pf != null && !payloadFuture.isDone()) {
            AuditSinks.emit(auditEvent(shared, "event.pause")
                    .put("event", eventName)
                    .build());
            pf.pause();
            return "pause";
        }

        try {
            Object payload = timeoutMillis > 0
                    ? payloadFuture.get(timeoutMillis, TimeUnit.MILLISECONDS)
                    : payloadFuture.get();
            if (shared != null) {
                shared.put(EVENT_PAYLOAD_KEY, payload);
                shared.remove(WAITING_EVENT_KEY);
            }
            AuditSinks.emit(auditEvent(shared, "event.received")
                    .put("event", eventName)
                    .build());
            return "default";
        } catch (TimeoutException te) {
            log.debug("EventWaitNode '{}' timed out after {} ms", eventName, timeoutMillis);
            AuditSinks.emit(auditEvent(shared, "event.timeout")
                    .put("event", eventName)
                    .put("timeoutMs", timeoutMillis)
                    .build());
            return "timeout";
        }
    }

    @Override
    public String post(FlowContext<?> shared, Void prepRes, String execRes) {
        return execRes;
    }
}
