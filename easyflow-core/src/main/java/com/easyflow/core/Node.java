package com.easyflow.core;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import com.easyflow.exception.EasyFlowException;
import com.easyflow.exception.FlowTimeoutException;
import com.easyflow.exception.NodeExecutionException;
import com.easyflow.observability.EasyFlowMetrics;
import com.easyflow.observability.EasyFlowTracing;
import com.easyflow.resilience.CircuitBreaker;
import com.easyflow.resilience.CircuitBreakerOpenException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Base computational Node representing a single step in a multi-agent flow.
 * P: Prep (Input) Data Type
 * E: Exec (Output) Data Type
 *
 * <p>Phase 3 additions:</p>
 * <ul>
 *   <li><b>Distributed tracing:</b> each {@link #_run(FlowContext)} execution
 *       creates an OpenTelemetry span.</li>
 *   <li><b>Metrics:</b> execution counters and timers recorded via Micrometer.</li>
 *   <li><b>Circuit breaker:</b> optional {@link CircuitBreaker} to short-circuit
 *       execution when a node is repeatedly failing.</li>
 *   <li><b>Exponential backoff with jitter:</b> optional retry backoff that grows
 *       exponentially with jitter, instead of a fixed {@link #waitDelayMs}.</li>
 * </ul>
 */
public abstract class Node<P, E> {
    private static final Logger log = LoggerFactory.getLogger(Node.class);

    private static final Tracer TRACER = EasyFlowTracing.getTracer();

    protected Map<String, Object> params = new HashMap<>();
    protected Map<String, Node<?, ?>> successors = new HashMap<>();

    protected int maxRetries;
    protected long waitDelayMs;
    protected long timeoutMs;
    protected String name;

    // Phase 3: resilience
    protected CircuitBreaker circuitBreaker;
    protected boolean useExponentialBackoff;
    protected long backoffBaseMs = 100;
    protected long maxBackoffMs = 30000;

    public Node() {
        this(1, 0, 0);
    }

    public Node(int maxRetries, long waitDelayMs) {
        this(maxRetries, waitDelayMs, 0);
    }

    public Node(int maxRetries, long waitDelayMs, long timeoutMs) {
        this(maxRetries, waitDelayMs, timeoutMs, false, 100, 30000);
    }

    public Node(int maxRetries, long waitDelayMs, long timeoutMs,
                boolean useExponentialBackoff, long backoffBaseMs, long maxBackoffMs) {
        this.maxRetries = maxRetries;
        this.waitDelayMs = waitDelayMs;
        this.timeoutMs = timeoutMs;
        this.useExponentialBackoff = useExponentialBackoff;
        this.backoffBaseMs = backoffBaseMs;
        this.maxBackoffMs = maxBackoffMs;
        this.name = getClass().getSimpleName();
    }

    public void setParams(Map<String, Object> params) {
        if (params != null) {
            this.params = new HashMap<>(params);
        }
    }

    /**
     * Thread-local override for {@link #params} populated by
     * {@link ParallelBatchFlow} so parallel subtasks each see their own
     * batch parameters without racing on the shared {@code params} field.
     *
     * <p>Nodes that participate in parallel batch orchestration should
     * read parameters through {@link #effectiveParams()} rather than the
     * raw {@code params} field; sequential flows and non-parallel code
     * paths continue to work unchanged either way.</p>
     */
    static final ThreadLocal<Map<String, Object>> PARAMS_OVERRIDE = new ThreadLocal<>();

    /**
     * Returns the parameter map the current thread should see: the
     * {@link #PARAMS_OVERRIDE thread-local override} when set (e.g.
     * inside a {@link ParallelBatchFlow} subtask), otherwise the shared
     * {@link #params} field.
     */
    public Map<String, Object> effectiveParams() {
        Map<String, Object> override = PARAMS_OVERRIDE.get();
        return override != null ? override : params;
    }

    public Map<String, Node<?, ?>> getSuccessors() {
        return successors;
    }

    public long getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(long timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public CircuitBreaker getCircuitBreaker() {
        return circuitBreaker;
    }

    public void setCircuitBreaker(CircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
    }

    public boolean isUseExponentialBackoff() {
        return useExponentialBackoff;
    }

    public void setUseExponentialBackoff(boolean useExponentialBackoff) {
        this.useExponentialBackoff = useExponentialBackoff;
    }

    public long getBackoffBaseMs() {
        return backoffBaseMs;
    }

    public void setBackoffBaseMs(long backoffBaseMs) {
        this.backoffBaseMs = backoffBaseMs;
    }

    public long getMaxBackoffMs() {
        return maxBackoffMs;
    }

    public void setMaxBackoffMs(long maxBackoffMs) {
        this.maxBackoffMs = maxBackoffMs;
    }

    public Node<?, ?> next(Node<?, ?> node, String action) {
        if (successors.containsKey(action)) {
            log.warn("Overwriting successor for action '{}'", action);
        }
        successors.put(action, node);
        return node;
    }

    public Node<?, ?> next(Node<?, ?> node) {
        return next(node, "default");
    }

    /** Prepares the input parameters based on the shared context */
    public abstract P prep(FlowContext<?> shared);

    /** Executes the core logic */
    public abstract E exec(P prepRes) throws Exception;

    /** Determines the next transition action based on results */
    public abstract String post(FlowContext<?> shared, P prepRes, E execRes);

    public E execFallback(P prepRes, Exception e) throws Exception {
        throw e;
    }

    private Counter executionCounter;
    private Timer executionTimer;

    private Counter executionCounter() {
        if (executionCounter == null) {
            executionCounter = EasyFlowMetrics.getRegistry().counter(
                    "easyflow.node.executions.total", "node", name);
        }
        return executionCounter;
    }

    private Timer executionTimer() {
        if (executionTimer == null) {
            executionTimer = EasyFlowMetrics.getRegistry().timer(
                    "easyflow.node.duration.seconds", "node", name);
        }
        return executionTimer;
    }

    private long computeBackoff(int retry) {
        long backoff = backoffBaseMs * (1L << retry);
        long jitter = (long) (Math.random() * backoff);
        long total = backoff + jitter;
        return Math.min(total, maxBackoffMs);
    }

    protected E _exec(P prepRes) throws Exception {
        Exception lastException = null;
        for (int retry = 0; retry < maxRetries; retry++) {
            long attemptStart = System.nanoTime();
            try {
                // Circuit breaker check
                if (circuitBreaker != null && !circuitBreaker.canExecute()) {
                    throw new CircuitBreakerOpenException(name);
                }

                E result;
                if (timeoutMs > 0) {
                    try {
                        result = CompletableFuture.supplyAsync(() -> {
                            try {
                                return exec(prepRes);
                            } catch (Exception ex) {
                                throw new CompletionException(ex);
                            }
                        }).get(timeoutMs, TimeUnit.MILLISECONDS);
                    } catch (TimeoutException te) {
                        throw new FlowTimeoutException(timeoutMs);
                    } catch (ExecutionException ee) {
                        Throwable cause = ee.getCause();
                        throw cause instanceof Exception ? (Exception) cause
                                : new EasyFlowException("Execution error", cause);
                    }
                } else {
                    result = exec(prepRes);
                }

                // Success
                if (circuitBreaker != null) {
                    circuitBreaker.onSuccess();
                }
                long durationMs = (System.nanoTime() - attemptStart) / 1_000_000;
                executionTimer().record(durationMs, TimeUnit.MILLISECONDS);
                executionCounter().increment();
                return result;

            } catch (Exception e) {
                // Timeouts are not retryable — propagate immediately
                if (e instanceof FlowTimeoutException) {
                    long durationMs = (System.nanoTime() - attemptStart) / 1_000_000;
                    executionTimer().record(durationMs, TimeUnit.MILLISECONDS);
                    executionCounter().increment();
                    throw e;
                }

                // Circuit breaker open — don't retry
                if (e instanceof CircuitBreakerOpenException) {
                    long durationMs = (System.nanoTime() - attemptStart) / 1_000_000;
                    executionTimer().record(durationMs, TimeUnit.MILLISECONDS);
                    executionCounter().increment();
                    throw e;
                }

                // Deliberate domain-level EasyFlow exceptions (tool errors,
                // autonomy / budget / guardrail / taint violations, ...) are
                // signalling intent, not transient failures. Pass them through
                // unchanged so callers can catch the specific type instead of
                // digging through a NodeExecutionException cause chain.
                if (e instanceof EasyFlowException) {
                    long durationMs = (System.nanoTime() - attemptStart) / 1_000_000;
                    executionTimer().record(durationMs, TimeUnit.MILLISECONDS);
                    executionCounter().increment();
                    throw e;
                }

                if (circuitBreaker != null) {
                    circuitBreaker.onFailure();
                }
                lastException = e;

                if (retry == maxRetries - 1) {
                    try {
                        E fallbackResult = execFallback(prepRes, e);
                        long durationMs = (System.nanoTime() - attemptStart) / 1_000_000;
                        executionTimer().record(durationMs, TimeUnit.MILLISECONDS);
                        executionCounter().increment();
                        return fallbackResult;
                    } catch (Exception fallbackEx) {
                        long durationMs = (System.nanoTime() - attemptStart) / 1_000_000;
                        executionTimer().record(durationMs, TimeUnit.MILLISECONDS);
                        executionCounter().increment();
                        throw new NodeExecutionException(name,
                                "Execution and fallback failed after " + maxRetries + " retries: "
                                        + reason(fallbackEx), fallbackEx);
                    }
                }

                long delayMs = useExponentialBackoff
                        ? computeBackoff(retry)
                        : waitDelayMs;
                if (delayMs > 0) {
                    Thread.sleep(delayMs);
                }
            }
        }
        throw new NodeExecutionException(name,
                "Execution failed after " + maxRetries + " retries: " + reason(lastException), lastException);
    }

    private static String reason(Throwable t) {
        if (t == null) return "unknown error";
        String message = t.getMessage();
        return message == null || message.isBlank() ? t.getClass().getSimpleName() : message;
    }

    /**
     * Thread-local {@link FlowContext} active for the current call to
     * {@link #_run(FlowContext)}. Node subclasses can read it from inside
     * {@link #exec(Object)} to emit mid-execution audit events without
     * having to thread the context through their prep payload.
     *
     * <p>With virtual-threaded parallel batches each per-item execution
     * runs on its own thread, so the thread-local correctly isolates
     * concurrent invocations.</p>
     */
    private static final ThreadLocal<FlowContext<?>> CURRENT_SHARED = new ThreadLocal<>();

    /**
     * Access the {@link FlowContext} active for the current {@code _run}
     * invocation on the calling thread, or {@code null} outside a run.
     */
    protected FlowContext<?> currentShared() {
        return CURRENT_SHARED.get();
    }

    /**
     * Public static accessor for the {@link FlowContext} active on the
     * calling thread's current {@code _run}. Intended for collaborators
     * (tools, guardrails, cost estimators) that run <em>inside</em> a
     * node's {@code exec} but are not themselves {@link Node}s and so
     * cannot call the protected {@link #currentShared()} overload.
     *
     * <p>Returns {@code null} when invoked outside an active flow — the
     * caller is responsible for null-checking before use.</p>
     */
    public static FlowContext<?> currentFlowContext() {
        return CURRENT_SHARED.get();
    }

    public String _run(FlowContext<?> shared) throws Exception {
        Span span = TRACER.spanBuilder("easyflow.node." + name).startSpan();
        long startNanos = System.nanoTime();
        AuditSinks.emit(auditEvent(shared, "node.start")
                .put("maxRetries", maxRetries)
                .build());
        FlowContext<?> previous = CURRENT_SHARED.get();
        CURRENT_SHARED.set(shared);
        try (var scope = span.makeCurrent()) {
            span.setAttribute("easyflow.node.name", name);
            P p = prep(shared);
            E e = _exec(p);
            String result = post(shared, p, e);
            span.setAttribute("easyflow.node.action", result);
            span.setStatus(StatusCode.OK);
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            AuditSinks.emit(auditEvent(shared, "node.end")
                    .put("action", result)
                    .put("durationMs", durationMs)
                    .build());
            return result;
        } catch (Exception e) {
            span.recordException(e);
            span.setStatus(StatusCode.ERROR, e.getMessage());
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            AuditSinks.emit(auditEvent(shared, "node.error")
                    .put("error", e.getClass().getSimpleName())
                    .put("message", e.getMessage())
                    .put("durationMs", durationMs)
                    .build());
            throw e;
        } finally {
            if (previous != null) CURRENT_SHARED.set(previous);
            else CURRENT_SHARED.remove();
            span.end();
        }
    }

    /**
     * Returns an {@link AuditEvent.Builder} pre-populated with the common
     * identity / correlation tags read from {@link FlowContextKeys} on the
     * supplied {@code shared} context. Callers add event-specific
     * payload fields on top.
     */
    protected AuditEvent.Builder auditEvent(FlowContext<?> shared, String type) {
        AuditEvent.Builder b = AuditEvent.builder(type).nodeName(name);
        if (shared != null) {
            b.flowId(shared.get(FlowContextKeys.FLOW_ID))
             .actorId(shared.get(FlowContextKeys.ACTOR_ID))
             .tenantId(shared.get(FlowContextKeys.TENANT_ID))
             .correlationId(shared.get(FlowContextKeys.CORRELATION_ID))
             .caseId(shared.get(FlowContextKeys.CASE_ID));
        }
        return b;
    }

    public String run(FlowContext<?> shared) throws Exception {
        if (!successors.isEmpty()) {
            log.warn("Node won't run successors correctly via run(). Use Flow instead.");
        }
        return _run(shared);
    }
}
