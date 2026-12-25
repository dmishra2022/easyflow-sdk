package com.easyflow.control;

import com.easyflow.audit.AuditEvent;
import com.easyflow.audit.AuditSinks;
import com.easyflow.core.Flow;
import com.easyflow.core.FlowContext;
import com.easyflow.core.FlowContextKeys;
import com.easyflow.core.Node;
import com.easyflow.persistence.FlowCheckpoint;
import com.easyflow.persistence.FlowPersistence;
import com.easyflow.persistence.FlowState;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;

/**
 * A {@link Flow} that supports pausing, checkpointing, and resuming.
 *
 * <p>When {@link #pause()} is called, the flow pauses at the next node
 * boundary (after the current node's {@code post()} completes). Call
 * {@link #createCheckpoint(FlowPersistence)} to persist the current state,
 * then {@link #resume(FlowCheckpoint)} to continue from the same point.</p>
 *
 * <p>Register all nodes with {@link #registerNode(String, Node)} so they can
 * be looked up by name when resuming from a checkpoint.</p>
 */
public class PausableFlow extends Flow {

    private String flowId;
    private final Map<String, Node<?, ?>> nodeRegistry = new HashMap<>();
    private final List<String> executionHistory = new ArrayList<>();

    private volatile boolean pauseRequested = false;
    private volatile Node<?, ?> currentNode;
    private volatile String lastAction;
    private volatile FlowContext<?> sharedContext;

    public PausableFlow(String flowId) {
        this.flowId = flowId;
    }

    public String getFlowId() {
        return flowId;
    }

    /**
     * Register a node by name so it can be resolved when resuming from a
     * checkpoint.
     */
    public void registerNode(String name, Node<?, ?> node) {
        nodeRegistry.put(name, node);
        node.setName(name);
        if (startNode == null) {
            start(node);
        }
    }

    /**
     * Request a pause. The flow will pause at the next node boundary.
     */
    public void pause() {
        pauseRequested = true;
    }

    public boolean isPauseRequested() {
        return pauseRequested;
    }

    public boolean isPaused() {
        return currentNode != null && pauseRequested;
    }

    public Node<?, ?> getCurrentNode() {
        return currentNode;
    }

    public String getLastAction() {
        return lastAction;
    }

    @Override
    protected String orch(FlowContext<?> shared, Map<String, Object> runParams) throws Exception {
        this.sharedContext = shared;
        Node<?, ?> curr = currentNode != null ? currentNode : startNode;
        this.currentNode = curr;

        PausableFlow previous = PausableFlowContext.current();
        PausableFlowContext.set(this);
        try {
            while (curr != null) {
                this.currentNode = curr;
                curr.setParams(runParams);
                lastAction = curr._run(shared);
                this.lastAction = lastAction;

                String nodeName = curr.getName();
                if (!executionHistory.contains(nodeName)) {
                    executionHistory.add(nodeName);
                }

                if (pauseRequested) {
                    // When the node explicitly routed to "pause" (TimerNode,
                    // EventWaitNode) resume should continue down the default
                    // branch — the pause is a scheduling instruction, not a
                    // business routing decision.
                    String resumeAction = "pause".equals(lastAction) ? "default" : lastAction;
                    this.currentNode = getNextNode(curr, resumeAction);
                    AuditSinks.emit(AuditEvent.builder("flow.pause")
                            .flowId(shared != null ? shared.get(FlowContextKeys.FLOW_ID) : flowId)
                            .nodeName(getName())
                            .put("pausedAt", curr.getName())
                            .put("resumeAction", resumeAction)
                            .put("lastAction", lastAction)
                            .build());
                    // Flow stays paused until resume() is called.
                    return lastAction;
                }

                curr = getNextNode(curr, lastAction);
            }
        } finally {
            if (previous != null) PausableFlowContext.set(previous);
            else PausableFlowContext.clear();
        }

        this.currentNode = null;
        return lastAction;
    }

    /**
     * Create a checkpoint of the current flow state and save it via the
     * provided persistence store.
     *
     * @return the saved checkpoint (with assigned ID)
     */
    public FlowCheckpoint createCheckpoint(FlowPersistence persistence) {
        FlowContext<Object> sharedObj = sharedContext != null
                ? (FlowContext<Object>) (FlowContext<?>) sharedContext
                : null;

        FlowState state = new FlowState(
                flowId,
                currentNode != null ? currentNode.getName() : null,
                lastAction,
                sharedObj,
                new ArrayList<>(executionHistory)
        );

        FlowCheckpoint checkpoint = new FlowCheckpoint(null, flowId, state);
        String id = persistence.save(checkpoint);
        checkpoint.setCheckpointId(id);
        return checkpoint;
    }

    /**
     * Resume execution from a previously saved checkpoint. Restores the
     * shared context, last action, and current node from the checkpoint's
     * state, then continues the flow from the registered node.
     *
     * @param checkpoint the checkpoint to resume from
     * @throws IllegalStateException if the current node is not registered
     */
    public void resume(FlowCheckpoint checkpoint) {
        FlowState state = checkpoint.getState();
        this.flowId = state.getFlowId();
        this.lastAction = state.getLastAction();
        this.sharedContext = state.getSharedContext();
        this.executionHistory.clear();
        if (state.getExecutionHistory() != null) {
            this.executionHistory.addAll(state.getExecutionHistory());
        }

        if (state.getCurrentNodeName() != null) {
            Node<?, ?> resumeNode = nodeRegistry.get(state.getCurrentNodeName());
            if (resumeNode == null) {
                throw new IllegalStateException(
                        "Node '" + state.getCurrentNodeName() + "' is not registered in this PausableFlow");
            }
            this.currentNode = resumeNode;
            this.startNode = resumeNode;
        } else {
            this.currentNode = startNode;
        }

        this.pauseRequested = false;
        emitResume("checkpoint", checkpoint.getCheckpointId());
    }

    /**
     * Clear pause state and reset the flow to its initial node.
     */
    public void reset() {
        this.currentNode = startNode;
        this.lastAction = null;
        this.pauseRequested = false;
        this.executionHistory.clear();
    }

    /**
     * Resume the flow at the instant previously set by a
     * {@link TimerNode}. If the deadline is still in the future, the
     * calling thread sleeps until it is reached before continuing.
     */
    public String resumeAt() throws Exception {
        if (sharedContext == null) {
            throw new IllegalStateException(
                    "resumeAt() requires a shared context; call run() first.");
        }
        Instant deadline = sharedContext.get(TimerNode.RESUME_AT_KEY);
        if (deadline != null) {
            Duration remaining = Duration.between(Instant.now(), deadline);
            if (remaining.toMillis() > 0) {
                Thread.sleep(remaining.toMillis());
            }
            sharedContext.remove(TimerNode.RESUME_AT_KEY);
        }
        pauseRequested = false;
        emitResume("timer", null);
        return orch(sharedContext, null);
    }

    /**
     * Deliver an external event by name to a waiting {@link EventWaitNode}
     * and resume the flow. If the current node is an {@link EventWaitNode}
     * matching {@code eventName}, its payload slot is populated before
     * execution continues.
     */
    public String resumeOnEvent(String eventName, Object payload) throws Exception {
        if (sharedContext == null) {
            throw new IllegalStateException(
                    "resumeOnEvent() requires a shared context; call run() first.");
        }
        Node<?, ?> waiting = currentNode;
        if (waiting instanceof EventWaitNode ewn
                && (eventName == null || eventName.equals(ewn.getEventName()))) {
            ewn.deliver(payload);
        }
        sharedContext.put(EventWaitNode.EVENT_PAYLOAD_KEY, payload);
        sharedContext.remove(EventWaitNode.WAITING_EVENT_KEY);
        pauseRequested = false;
        emitResume("event", eventName);
        return orch(sharedContext, null);
    }

    private void emitResume(String kind, String detail) {
        AuditEvent.Builder b = AuditEvent.builder("flow.resume")
                .flowId(sharedContext != null
                        ? sharedContext.get(FlowContextKeys.FLOW_ID) : flowId)
                .nodeName(getName())
                .put("resumeKind", kind);
        if (currentNode != null) b.put("resumeAt", currentNode.getName());
        if (detail != null) b.put("detail", detail);
        AuditSinks.emit(b.build());
    }
}
