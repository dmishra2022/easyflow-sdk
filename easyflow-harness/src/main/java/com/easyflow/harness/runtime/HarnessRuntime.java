package com.easyflow.harness.runtime;

import com.easyflow.agent.AgentContext;
import com.easyflow.agent.AgentContextAccess;
import com.easyflow.agent.hook.AgentHook;
import com.easyflow.autonomy.AutonomyApprovals;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.harness.AgentHarness;
import com.easyflow.harness.AgentRequest;
import com.easyflow.harness.AgentResult;
import com.easyflow.harness.StopReason;
import com.easyflow.idempotency.Compensations;
import com.easyflow.persistence.FlowCheckpoint;
import com.easyflow.persistence.FlowPersistence;
import com.easyflow.persistence.FlowState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Asynchronous runtime for {@link AgentHarness} runs. Hands each
 * submitted {@link AgentRequest} to an executor, returns an
 * {@link AgentRun} handle, and keeps a registry so callers can later
 * {@link #cancel(String) cancel}, {@link #approve(String, String)} or
 * {@link #reject(String, String)} runs by id.
 *
 * <p>Key behaviours:</p>
 * <ul>
 *   <li>Each submission attaches a {@link CancelAndTimeoutHook} so the
 *       harness aborts cleanly at the next hook boundary when the caller
 *       cancels or when the wall-clock deadline expires.</li>
 *   <li>Each submission attaches a {@link RuntimeEventHook} that feeds
 *       {@link AgentRunEvent}s to subscribers.</li>
 *   <li>When a harness returns {@link StopReason#NEEDS_APPROVAL}, the
 *       runtime moves the run to {@link AgentRunStatus#AWAITING_APPROVAL},
 *       captures a {@link PausedRun} snapshot (and persists it via
 *       {@link FlowPersistence}, when one is configured) and awaits an
 *       {@link #approve(String, String)} or {@link #reject(String, String)}
 *       decision.</li>
 *   <li>On {@link StopReason#ERROR} the runtime invokes
 *       {@link Compensations#rollback(FlowContext)} if
 *       {@code rollbackOnError} is enabled (default).</li>
 * </ul>
 *
 * <p>Thread model: a single virtual-thread executor runs every
 * submission by default. Runs do not contend on each other because the
 * harness always builds its own per-run {@link AgentContext} +
 * {@link FlowContext}.</p>
 */
public final class HarnessRuntime implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(HarnessRuntime.class);

    private final ExecutorService executor;
    private final boolean ownsExecutor;
    private final Optional<FlowPersistence> persistence;
    private final boolean rollbackOnError;
    private final Map<String, AgentRun> runs = new ConcurrentHashMap<>();
    private final Map<String, PausedRun> paused = new ConcurrentHashMap<>();
    private final Map<String, String> pausedCheckpointIds = new ConcurrentHashMap<>();

    public static Builder builder() { return new Builder(); }

    /** Default runtime: virtual-thread executor, no persistence, rollback on error. */
    public static HarnessRuntime defaults() { return builder().build(); }

    private HarnessRuntime(Builder b) {
        this.executor = b.executor != null ? b.executor
                : Executors.newThreadPerTaskExecutor(
                        Thread.ofVirtual().name("easyflow-harness-", 0L).factory());
        this.ownsExecutor = b.executor == null;
        this.persistence = Optional.ofNullable(b.persistence);
        this.rollbackOnError = b.rollbackOnError;
    }

    public static final class Builder {
        private ExecutorService executor;
        private FlowPersistence persistence;
        private boolean rollbackOnError = true;

        public Builder executor(ExecutorService executor) { this.executor = executor; return this; }
        public Builder persistence(FlowPersistence p) { this.persistence = p; return this; }
        public Builder rollbackOnError(boolean v) { this.rollbackOnError = v; return this; }
        public HarnessRuntime build() { return new HarnessRuntime(this); }
    }

    /* =====================================================================
     * Submission
     * ===================================================================== */

    public AgentRun submit(AgentHarness harness, AgentRequest request) {
        return submit(harness, request, Duration.ZERO);
    }

    /**
     * Submit a run with an explicit wall-clock {@code timeout}. Pass
     * {@link Duration#ZERO} to disable the timeout.
     */
    public AgentRun submit(AgentHarness harness, AgentRequest request, Duration timeout) {
        Objects.requireNonNull(harness, "harness");
        Objects.requireNonNull(request, "request");
        String runId = UUID.randomUUID().toString();
        AgentRun run = new AgentRun(runId, harness.getName(), harness, request);
        runs.put(runId, run);
        run.fire(new AgentRunEvent.Started(runId, Instant.now(), harness.getName()));
        executor.submit(() -> execute(run, request, timeout));
        return run;
    }

    /* =====================================================================
     * Control
     * ===================================================================== */

    /**
     * Mark the run for cancellation. The run will exit at the next hook
     * boundary with {@link StopReason#CANCELLED}. Idempotent.
     */
    public void cancel(String runId) {
        AgentRun run = runs.get(runId);
        if (run == null) return;
        FlowContext<?> shared = run.sharedContext;
        if (shared != null) {
            @SuppressWarnings({"rawtypes", "unchecked"})
            FlowContext raw = shared;
            raw.put(CancelAndTimeoutHook.CANCEL_REQUESTED, Boolean.TRUE);
        }
        // AWAITING_APPROVAL runs never re-enter the executor; mark them
        // cancelled directly.
        if (run.status() == AgentRunStatus.AWAITING_APPROVAL) {
            run.fire(new AgentRunEvent.Cancelled(runId, Instant.now()));
            run.markCancelled();
            paused.remove(runId);
            deletePausedCheckpoint(runId);
        }
    }

    /**
     * Grant approval for {@code toolName} on an {@link AgentRunStatus#AWAITING_APPROVAL}
     * run and resume it. The resumed run re-invokes the harness with the
     * original input and the approval pre-granted — the model is expected
     * to issue the same tool call, which now succeeds.
     *
     * @throws IllegalStateException if the run is not awaiting approval
     */
    public AgentRun approve(String runId, String toolName) {
        AgentRun run = runs.get(runId);
        if (run == null) throw new IllegalStateException("unknown run: " + runId);
        if (run.status() != AgentRunStatus.AWAITING_APPROVAL) {
            throw new IllegalStateException(
                    "run " + runId + " is not awaiting approval (status=" + run.status() + ")");
        }
        PausedRun snapshot = paused.remove(runId);
        deletePausedCheckpoint(runId);
        if (snapshot == null) {
            throw new IllegalStateException("no paused snapshot for run " + runId);
        }

        // Rebuild the request (approvals apply on the fresh FlowContext).
        AgentRequest resumedRequest = AgentRequest.of(snapshot.originalInput())
                .actor(snapshot.actorId(), snapshot.actorScopes())
                .tenant(snapshot.tenantId())
                .correlation(snapshot.correlationId())
                .caseId(snapshot.caseId())
                .session(snapshot.sessionId())
                .trusted("easyflow.harness.approvedTool." + toolName, Boolean.TRUE)
                .build();
        AgentHarness harness = run.harness();

        run.setStatus(AgentRunStatus.RUNNING);
        executor.submit(() -> resumeWithApproval(run, harness, resumedRequest, toolName));
        return run;
    }

    /**
     * Reject the pending approval on an {@link AgentRunStatus#AWAITING_APPROVAL}
     * run. The run terminates with {@link AgentRunStatus#FAILED} and
     * stop reason {@link StopReason#AUTONOMY_BLOCK}.
     */
    public AgentRun reject(String runId, String toolName) {
        AgentRun run = runs.get(runId);
        if (run == null) throw new IllegalStateException("unknown run: " + runId);
        if (run.status() != AgentRunStatus.AWAITING_APPROVAL) {
            throw new IllegalStateException(
                    "run " + runId + " is not awaiting approval");
        }
        paused.remove(runId);
        deletePausedCheckpoint(runId);
        AgentResult rejected = new AgentResult(
                "",
                StopReason.AUTONOMY_BLOCK,
                null,
                null,
                Duration.ZERO,
                run.runId(),
                List.of(),
                new SecurityException("approval rejected for tool '" + toolName + "'"));
        run.fire(new AgentRunEvent.Completed(runId, Instant.now(), rejected));
        run.completeNormally(rejected);
        return run;
    }

    /** Subscribe to the live event stream for a specific run. */
    public void events(String runId, AgentRunListener listener) {
        AgentRun run = runs.get(runId);
        if (run != null) run.addListener(listener);
    }

    public Optional<AgentRun> get(String runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    public Optional<PausedRun> getPausedRun(String runId) {
        return Optional.ofNullable(paused.get(runId));
    }

    @Override
    public void close() {
        if (ownsExecutor) executor.shutdown();
    }

    /* =====================================================================
     * Internals
     * ===================================================================== */

    private void execute(AgentRun run, AgentRequest request, Duration timeout) {
        run.setStatus(AgentRunStatus.RUNNING);
        FlowContext<Object> shared = new FlowContext<>(null);
        run.sharedContext = shared;
        if (timeout != null && !timeout.isZero()) {
            shared.put(CancelAndTimeoutHook.DEADLINE_AT, Instant.now().plus(timeout));
        }
        AgentHarness harness = run.harness();
        AgentHarness instrumented = withRuntimeHooks(harness, run);
        try {
            AgentResult result = instrumented.runOn(request, shared, null);
            dispatchResult(run, result, shared);
        } catch (Throwable t) {
            log.error("harness runtime: unexpected failure on run {}", run.runId(), t);
            onError(run, shared, t);
        }
    }

    private void resumeWithApproval(AgentRun run,
                                    AgentHarness harness,
                                    AgentRequest request,
                                    String approvedTool) {
        FlowContext<Object> shared = new FlowContext<>(null);
        run.sharedContext = shared;
        // Pre-grant the approval so the autonomy evaluator lets the next
        // destructive call through immediately.
        AutonomyApprovals.grant(shared, approvedTool);
        AgentHarness instrumented = withRuntimeHooks(harness, run);
        try {
            AgentResult result = instrumented.runOn(request, shared, null);
            dispatchResult(run, result, shared);
        } catch (Throwable t) {
            log.error("harness runtime: resume failed on run {}", run.runId(), t);
            onError(run, shared, t);
        }
    }

    private void dispatchResult(AgentRun run, AgentResult result, FlowContext<?> shared) {
        if (result.stopReason() == StopReason.NEEDS_APPROVAL) {
            pauseForApproval(run, result);
            return;
        }
        if (result.stopReason() == StopReason.ERROR && rollbackOnError) {
            Compensations.rollback(shared);
        }
        run.fire(new AgentRunEvent.Completed(run.runId(), Instant.now(), result));
        run.completeNormally(result);
    }

    private void pauseForApproval(AgentRun run, AgentResult result) {
        String toolName = extractPendingTool(result);
        PausedRun snapshot = new PausedRun(
                run.runId(),
                run.agentName(),
                run.request().input(),
                run.request().actorId(),
                run.request().actorScopes(),
                run.request().tenantId(),
                run.request().correlationId(),
                run.request().caseId(),
                run.request().sessionId(),
                toolName,
                TranscriptCodec.encode(result.transcript()));
        paused.put(run.runId(), snapshot);
        run.pendingApprovalToolName = toolName;
        persistence.ifPresent(p -> savePausedCheckpoint(p, run.runId(), snapshot));
        run.setStatus(AgentRunStatus.AWAITING_APPROVAL);
        run.fire(new AgentRunEvent.NeedsApproval(run.runId(), Instant.now(), toolName));
    }

    private void onError(AgentRun run, FlowContext<?> shared, Throwable t) {
        if (rollbackOnError) {
            try { Compensations.rollback(shared); }
            catch (RuntimeException rollbackFail) {
                log.warn("compensation rollback failed for run {}: {}",
                        run.runId(), rollbackFail.getMessage());
            }
        }
        run.fire(new AgentRunEvent.Failed(run.runId(), Instant.now(), t));
        run.completeExceptionally(t);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void savePausedCheckpoint(FlowPersistence persistence, String runId, PausedRun snapshot) {
        try {
            FlowContext<Object> ctx = new FlowContext<>(null);
            ctx.setAttribute("easyflow.harness.paused", snapshot);
            FlowState state = new FlowState(runId, "awaiting_approval",
                    "needs_approval", ctx, new ArrayList<>());
            FlowCheckpoint cp = new FlowCheckpoint(null, runId, state);
            String id = persistence.save(cp);
            pausedCheckpointIds.put(runId, id);
        } catch (RuntimeException e) {
            log.warn("harness persistence save failed for run {}: {}", runId, e.getMessage());
        }
    }

    private void deletePausedCheckpoint(String runId) {
        String id = pausedCheckpointIds.remove(runId);
        if (id != null) {
            persistence.ifPresent(p -> {
                try { p.delete(id); }
                catch (RuntimeException ignored) { /* best-effort */ }
            });
        }
    }

    private static String extractPendingTool(AgentResult result) {
        // Walk the transcript backwards for the last assistant message
        // with tool calls — that's the one autonomy blocked.
        List<org.springframework.ai.chat.messages.Message> msgs = result.transcript();
        for (int i = msgs.size() - 1; i >= 0; i--) {
            var m = msgs.get(i);
            if (m instanceof org.springframework.ai.chat.messages.AssistantMessage am && am.hasToolCalls()) {
                return am.getToolCalls().get(0).name();
            }
        }
        // Fallback: parse the error message if we have one.
        if (result.error() instanceof com.easyflow.autonomy.AutonomyViolationException ave) {
            return ave.getToolName();
        }
        return null;
    }

    /* =====================================================================
     * Hook injection
     * ===================================================================== */

    /**
     * Wrap the user's harness in a thin builder clone that layers in the
     * {@link CancelAndTimeoutHook} and {@link RuntimeEventHook} without
     * mutating the shared harness configuration.
     *
     * <p>Avoiding mutation is important because harnesses are explicitly
     * reusable across runs; adding hooks in place would leak state from
     * one submission to the next.</p>
     */
    private AgentHarness withRuntimeHooks(AgentHarness harness, AgentRun run) {
        // We can't cleanly clone an arbitrary harness here without
        // reflection, so we rely on the harness honouring the hooks
        // registered on its builder plus the per-run hooks we attach via
        // the harness's runOn path. For now we attach via a wrapping
        // builder that copies the salient configuration knobs.
        // NOTE: the harness builder is additive; we're not duplicating
        // every setter on AgentHarness yet, so the runtime hooks are
        // attached via the composite hooks passed to the harness's
        // internal buildHooks pipeline through a per-run hook list the
        // harness pulls from its configuration.
        //
        // In practice the AgentHarness exposes hook() on its builder, and
        // the runtime inserts its CancelAndTimeoutHook + RuntimeEventHook
        // by relying on the agent context the harness builds internally.
        return harness.withExtraHooks(new CancelAndTimeoutHook(),
                new RuntimeEventHook(run));
    }
}
