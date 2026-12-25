package com.easyflow.core;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import com.easyflow.exception.FlowStepLimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Orchestrates a series of nodes in a flow structure, tracking state transitions.
 */
public class Flow extends Node<FlowContext<?>, String> {
    private static final Logger log = LoggerFactory.getLogger(Flow.class);

    /** Default upper bound on {@link #orch} node transitions per run. */
    public static final int DEFAULT_MAX_STEPS = 10_000;

    protected Node<?, ?> startNode;

    /**
     * Hard cap on how many node transitions {@link #orch} will take in a
     * single run. Set to {@code <= 0} to disable the limit (not
     * recommended). Prevents a looping agent / mis-wired graph from
     * spinning forever.
     */
    protected int maxSteps = DEFAULT_MAX_STEPS;

    public Flow() {
        super();
    }

    public Flow(Node<?, ?> startNode) {
        this.startNode = startNode;
    }

    public Node<?, ?> start(Node<?, ?> startNode) {
        this.startNode = startNode;
        return startNode;
    }

    public Node<?, ?> getStartNode() {
        return startNode;
    }

    public int getMaxSteps() {
        return maxSteps;
    }

    /**
     * Configure the upper bound on {@link #orch} node transitions per
     * run. Values {@code <= 0} disable the limit.
     */
    public Flow setMaxSteps(int maxSteps) {
        this.maxSteps = maxSteps;
        return this;
    }

    public Node<?, ?> getNextNode(Node<?, ?> curr, String action) {
        String act = action != null ? action : "default";
        Node<?, ?> nxt = curr.getSuccessors().get(act);
        if (nxt == null && !curr.getSuccessors().isEmpty()) {
            log.warn("Flow ends: '{}' not found in {}", act, curr.getSuccessors().keySet());
        }
        return nxt;
    }

    protected String orch(FlowContext<?> shared, Map<String, Object> runParams) throws Exception {
        Node<?, ?> curr = startNode;
        Map<String, Object> p = runParams != null ? new HashMap<>(runParams) : new HashMap<>(this.params);
        String lastAction = null;
        int steps = 0;
        String lastNodeName = curr != null ? curr.getName() : getName();

        while (curr != null) {
            if (maxSteps > 0 && steps >= maxSteps) {
                AuditSinks.emit(AuditEvent.builder("flow.stepLimit")
                        .flowId(shared != null ? shared.get(FlowContextKeys.FLOW_ID) : null)
                        .nodeName(getName())
                        .put("limit", maxSteps)
                        .put("steps", steps)
                        .put("lastNode", lastNodeName)
                        .put("lastAction", lastAction)
                        .build());
                throw new FlowStepLimitExceededException(maxSteps, lastNodeName);
            }
            curr.setParams(p);
            lastNodeName = curr.getName();
            lastAction = curr._run(shared);
            steps++;
            curr = getNextNode(curr, lastAction);
        }
        return lastAction;
    }

    @Override
    public FlowContext<?> prep(FlowContext<?> shared) {
        return shared; 
    }

    @Override
    public String exec(FlowContext<?> prepRes) throws Exception {
        return orch(prepRes, null);
    }

    @Override
    public String post(FlowContext<?> shared, FlowContext<?> prepRes, String execRes) {
        return execRes;
    }

    @Override
    public String _run(FlowContext<?> shared) throws Exception {
        boolean weOwnFlowId = false;
        if (shared != null && shared.get(FlowContextKeys.FLOW_ID) == null) {
            shared.put(FlowContextKeys.FLOW_ID, UUID.randomUUID().toString());
            weOwnFlowId = true;
        }
        AuditSinks.emit(AuditEvent.builder("flow.start")
                .flowId(shared != null ? shared.get(FlowContextKeys.FLOW_ID) : null)
                .nodeName(getName())
                .actorId(shared != null ? shared.get(FlowContextKeys.ACTOR_ID) : null)
                .tenantId(shared != null ? shared.get(FlowContextKeys.TENANT_ID) : null)
                .correlationId(shared != null ? shared.get(FlowContextKeys.CORRELATION_ID) : null)
                .caseId(shared != null ? shared.get(FlowContextKeys.CASE_ID) : null)
                .build());
        try {
            FlowContext<?> p = prep(shared);
            String o = orch(shared, this.params);
            String result = post(shared, p, o);
            AuditSinks.emit(AuditEvent.builder("flow.end")
                    .flowId(shared != null ? shared.get(FlowContextKeys.FLOW_ID) : null)
                    .nodeName(getName())
                    .put("action", result)
                    .build());
            return result;
        } catch (Exception e) {
            AuditSinks.emit(AuditEvent.builder("flow.error")
                    .flowId(shared != null ? shared.get(FlowContextKeys.FLOW_ID) : null)
                    .nodeName(getName())
                    .put("error", e.getClass().getSimpleName())
                    .put("message", e.getMessage())
                    .build());
            throw e;
        } finally {
            if (weOwnFlowId && shared != null) {
                // leave the id on the context so late-emitted events (e.g. by
                // a resume) can still correlate to the same run
            }
        }
    }
}
