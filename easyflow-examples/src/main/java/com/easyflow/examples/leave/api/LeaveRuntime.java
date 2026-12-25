package com.easyflow.examples.leave.api;

import com.easyflow.control.ApprovalGateNode;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.examples.leave.LeaveSystems;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.LeaveTypes.ParentalLeaveRequest;
import com.easyflow.examples.leave.ParentalLeaveAgentFlow;
import com.easyflow.examples.leave.tools.CreateHrCaseDraftTool;
import com.easyflow.harness.runtime.HarnessRuntime;
import com.easyflow.idempotency.Compensations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * In-process registry of parental-leave flows the HTTP API has started.
 *
 * <p>Each {@code POST /api/leave/requests} call creates a new
 * {@link ParentalLeaveAgentFlow}, drops it in {@link #flows}, and runs
 * it on a virtual-thread executor. The flow will reach the
 * {@link ApprovalGateNode}, block, and let the HTTP response return
 * immediately; a later {@code approve} / {@code reject} call just
 * unblocks the gate.</p>
 *
 * <h2>Harness-runtime integration (Phase 8)</h2>
 *
 * <p>The reasoning phase inside each leave flow is now a
 * {@code HarnessAgentNode} built from an {@link com.easyflow.harness.AgentHarness}.
 * The shared {@link HarnessRuntime} bean published by
 * {@code EasyFlowHarnessAutoConfiguration} is still injected here so
 * that (a) its {@code easyflow.harness.*} property binding and metric
 * tags are active for every reasoning-phase model call, and (b) future
 * maintenance can migrate individual runs to the fully-durable
 * {@link HarnessRuntime#submit(com.easyflow.harness.AgentHarness,
 * com.easyflow.harness.AgentRequest) submit} path without touching the
 * controllers.</p>
 *
 * <p>The flow registry is in memory: in-flight flows go away with the
 * JVM (records and the audit timeline are in the database). Replace the executor with
 * {@link com.easyflow.persistence.jdbc.JdbcFlowPersistence} if you need
 * crash-safe recovery (see the pause/resume E2E test for the pattern).</p>
 */
@Component
public class LeaveRuntime {

    private static final Logger log = LoggerFactory.getLogger(LeaveRuntime.class);

    /**
     * Everything we remember about an in-flight flow. Lives in-memory
     * only; the controller returns the id and callers quote it on
     * approve / reject / inspect endpoints.
     */
    public static final class RunningFlow {
        public final String flowId;
        public final ParentalLeaveAgentFlow flow;
        public final FlowContext<Object> shared;
        public final ParentalLeaveRequest request;
        public final String actorId;
        public volatile String status;        // RUNNING | COMPLETED | FAILED
        public volatile String failureMessage;

        public RunningFlow(String flowId,
                           ParentalLeaveAgentFlow flow,
                           FlowContext<Object> shared,
                           ParentalLeaveRequest request,
                           String actorId) {
            this.flowId = flowId;
            this.flow = flow;
            this.shared = shared;
            this.request = request;
            this.actorId = actorId;
            this.status = "RUNNING";
        }
    }

    private final Map<String, RunningFlow> flows = new ConcurrentHashMap<>();

    private final LeaveSystems systems;
    private final LeaveChatClientFactory chatClientFactory;
    private final ExecutorService executor =
            Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("leave-flow-", 1).factory());
    /**
     * Shared harness runtime. Injected via {@link ObjectProvider} so the
     * leave app can boot even when {@code easyflow.harness.enabled=false}
     * (the auto-config is disabled) — the leave flow still works, the
     * reasoning phase just loses the HarnessRuntime's cancel / event
     * surface. {@code null} if the bean is absent.
     */
    private final HarnessRuntime harnessRuntime;

    @Autowired
    public LeaveRuntime(LeaveSystems systems,
                        LeaveChatClientFactory chatClientFactory,
                        ObjectProvider<HarnessRuntime> harnessRuntimeProvider) {
        this.systems = systems;
        this.chatClientFactory = chatClientFactory;
        this.harnessRuntime = harnessRuntimeProvider.getIfAvailable();
        if (this.harnessRuntime != null) {
            log.info("Leave runtime wired to shared HarnessRuntime "
                    + "(harness-driven reasoning phase).");
        }
    }

    public LeaveSystems systems() { return systems; }

    /** Expose the shared HarnessRuntime for tests + /admin introspection. */
    public HarnessRuntime harnessRuntime() { return harnessRuntime; }

    public RunningFlow get(String flowId) { return flows.get(flowId); }

    public Map<String, RunningFlow> all() { return Map.copyOf(flows); }

    /**
     * Start a new parental-leave flow for the supplied request. Returns
     * the newly-created {@link RunningFlow}; the flow runs on a virtual
     * thread and will block at the approval gate.
     */
    public RunningFlow start(ParentalLeaveRequest request,
                             String actorId,
                             java.util.List<String> scopes,
                             String tenantId,
                             String correlationId) {
        String flowId = "leave-" + UUID.randomUUID();
        ParentalLeaveAgentFlow flow = ParentalLeaveAgentFlow.build(
                flowId, chatClientFactory.clientFor(request), systems);
        FlowContext<Object> shared = flow.newContextFor(
                request, actorId, scopes, tenantId, correlationId, null);

        // Pin the audit flow id to the registry flow id so that
        // GET /audit?flowId=X returns the exact events the SDK emitted
        // during run X. Flow._run() otherwise generates a fresh UUID.
        shared.put(FlowContextKeys.FLOW_ID, flowId);

        RunningFlow running = new RunningFlow(flowId, flow, shared, request, actorId);
        flows.put(flowId, running);

        executor.submit(() -> {
            try {
                flow.flow().run(shared);
                running.status = "COMPLETED";
                log.info("flow {} completed", flowId);
            } catch (Exception e) {
                running.status = "FAILED";
                running.failureMessage = e.getMessage();
                log.warn("flow {} failed: {}", flowId, e.toString());

                // Saga semantics: the flow left compensation entries on
                // the context (each IdempotentNode registers one on
                // success). The SDK does NOT auto-fire them when run()
                // throws — the caller is in control of when to roll
                // back. Here we want "fail-fast then roll back" so a
                // leaked payroll task doesn't survive an HRIS outage.
                try {
                    int ran = Compensations.rollback(shared);
                    if (ran > 0) {
                        log.info("flow {} ran {} compensation(s) after failure",
                                flowId, ran);
                    }
                } catch (Exception rollbackErr) {
                    log.error("flow {} compensation rollback failed: {}",
                            flowId, rollbackErr.toString());
                }
            }
        });
        return running;
    }

    /** Approve the gate on an in-flight flow. */
    public boolean approve(String flowId, String approver) {
        RunningFlow running = flows.get(flowId);
        if (running == null) return false;
        running.flow.approvalGate().approve(approver);
        return true;
    }

    /** Reject the gate on an in-flight flow. */
    public boolean reject(String flowId, String approver, String reason) {
        RunningFlow running = flows.get(flowId);
        if (running == null) return false;
        running.flow.approvalGate().reject(approver, reason);
        return true;
    }

    /** Draft case summary (null before the model finishes drafting). */
    public LeaveCase draftFor(String flowId) {
        RunningFlow running = flows.get(flowId);
        if (running == null) return null;
        return (LeaveCase) running.shared.getAttribute(
                CreateHrCaseDraftTool.DRAFT_CASE);
    }

    /**
     * Drop every flow from the registry and return how many we forgot.
     * In-flight virtual threads keep running to completion against the
     * SDK — they just become un-addressable via the API. In practice the
     * admin {@code /reset} endpoint calls this to
     * guarantee the client sees a clean slate after reset.
     */
    public int clearAll() {
        int n = flows.size();
        flows.clear();
        return n;
    }
}
