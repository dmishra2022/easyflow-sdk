package com.easyflow.harness.runtime;

import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;
import com.easyflow.core.FlowContext;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Handle to a run submitted through a {@link HarnessRuntime}. The handle
 * is thread-safe and may be passed between threads; most state updates
 * happen on the runtime's worker thread.
 *
 * <p>Typical usage:</p>
 * <pre>
 *   AgentRun run = runtime.submit(myHarness, AgentRequest.just("hi"));
 *   AgentResult result = run.await();
 * </pre>
 *
 * <p>While the run is in {@link AgentRunStatus#AWAITING_APPROVAL} state,
 * callers resolve the gate via {@link HarnessRuntime#approve(String, String)}
 * or {@link HarnessRuntime#reject(String, String)} and then call
 * {@link #await()} again to see the final result.</p>
 */
public final class AgentRun {

    private final String runId;
    private final String agentName;
    private final AgentHarness harness;
    private final AgentRequest request;
    private final Instant startedAt;

    private final AtomicReference<AgentRunStatus> status =
            new AtomicReference<>(AgentRunStatus.PENDING);
    private final AtomicReference<AgentResult> result = new AtomicReference<>();
    private final AtomicReference<Throwable> error = new AtomicReference<>();
    private final CountDownLatch done = new CountDownLatch(1);
    private final List<AgentRunListener> listeners = new CopyOnWriteArrayList<>();
    private final ConcurrentLinkedQueue<AgentRunEvent> buffered = new ConcurrentLinkedQueue<>();

    // Package-private: filled in by the runtime when it schedules the run.
    volatile FlowContext<?> sharedContext;
    volatile String pendingApprovalToolName;

    AgentRun(String runId, String agentName, AgentHarness harness, AgentRequest request) {
        this.runId = Objects.requireNonNull(runId, "runId");
        this.agentName = agentName;
        this.harness = harness;
        this.request = request;
        this.startedAt = Instant.now();
    }

    public String runId()          { return runId; }
    public String agentName()      { return agentName; }
    public AgentHarness harness()  { return harness; }
    public AgentRequest request()  { return request; }
    public Instant startedAt()     { return startedAt; }

    public AgentRunStatus status() { return status.get(); }

    public boolean isDone() {
        AgentRunStatus s = status.get();
        return s == AgentRunStatus.COMPLETED
                || s == AgentRunStatus.FAILED
                || s == AgentRunStatus.CANCELLED;
    }

    public boolean isAwaitingApproval() {
        return status.get() == AgentRunStatus.AWAITING_APPROVAL;
    }

    /** Block until the run reaches a terminal state and return its result. */
    public AgentResult await() throws InterruptedException, ExecutionException {
        done.await();
        Throwable e = error.get();
        if (e != null) throw new ExecutionException(e);
        return result.get();
    }

    /** Block for at most {@code timeout}; throws {@link TimeoutException} if still running. */
    public AgentResult await(Duration timeout)
            throws InterruptedException, ExecutionException, TimeoutException {
        if (!done.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            throw new TimeoutException("run " + runId + " did not complete within " + timeout);
        }
        Throwable e = error.get();
        if (e != null) throw new ExecutionException(e);
        return result.get();
    }

    /**
     * Subscribe to this run's events. Listeners added after terminal
     * events have fired will be replayed the buffered history in order so
     * late subscribers can still reconstruct the run.
     */
    public AgentRun addListener(AgentRunListener listener) {
        if (listener == null) return this;
        listeners.add(listener);
        for (AgentRunEvent ev : buffered) {
            safeDeliver(listener, ev);
        }
        return this;
    }

    /* ----- package-private machinery driven by the runtime ------------ */

    void setStatus(AgentRunStatus next) { status.set(next); }

    void completeNormally(AgentResult r) {
        result.set(r);
        status.set(AgentRunStatus.COMPLETED);
        done.countDown();
    }

    void completeExceptionally(Throwable t) {
        error.set(t);
        status.set(AgentRunStatus.FAILED);
        done.countDown();
    }

    void markCancelled() {
        if (!isDone()) {
            status.set(AgentRunStatus.CANCELLED);
            done.countDown();
        }
    }

    void fire(AgentRunEvent event) {
        buffered.add(event);
        for (AgentRunListener l : listeners) safeDeliver(l, event);
    }

    private void safeDeliver(AgentRunListener l, AgentRunEvent ev) {
        try { l.onEvent(ev); }
        catch (Throwable ignored) { /* logged by the runtime */ }
    }

    List<AgentRunEvent> bufferedEvents() { return List.copyOf(buffered); }
}
