package com.easyflow.control;

import com.easyflow.audit.AuditSinks;
import com.easyflow.core.FlowContext;
import com.easyflow.core.Node;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A node that pauses the flow waiting for human approval.
 *
 * <p>{@link #exec(Void)} blocks on a {@link CompletableFuture} until
 * {@link #approve(String)} or {@link #reject(String, String)} is called from
 * another thread. The returned decision ("approved" or "rejected") is used
 * as the transition action by {@link #post(FlowContext, Void, String)}.</p>
 *
 * <p>Typical flow wiring:</p>
 * <pre>
 *   ApprovalGateNode gate = new ApprovalGateNode();
 *   gate.next(humanReviewNode, "approved");
 *   gate.next(escalationNode, "rejected");
 * </pre>
 */
public class ApprovalGateNode extends Node<Void, String> {

    public enum State {
        PENDING, APPROVED, REJECTED
    }

    private volatile State currentState = State.PENDING;
    private final CompletableFuture<String> decisionFuture = new CompletableFuture<>();
    private String approver;
    private String reason;
    private long approveTimeoutMs = 0; // 0 = no timeout

    public ApprovalGateNode() {
        super(1, 0); // no retries, no wait
    }

    /**
     * Approve the gate. Unblocks {@link #exec(Void)} with "approved".
     */
    public synchronized void approve(String approver) {
        if (currentState != State.PENDING) {
            return; // already decided
        }
        this.approver = approver;
        this.currentState = State.APPROVED;
        this.decisionFuture.complete("approved");
    }

    /**
     * Reject the gate. Unblocks {@link #exec(Void)} with "rejected".
     */
    public synchronized void reject(String approver, String reason) {
        if (currentState != State.PENDING) {
            return; // already decided
        }
        this.approver = approver;
        this.reason = reason;
        this.currentState = State.REJECTED;
        this.decisionFuture.complete("rejected");
    }

    public State getState() {
        return currentState;
    }

    public String getApprover() {
        return approver;
    }

    public String getReason() {
        return reason;
    }

    public long getApproveTimeoutMs() {
        return approveTimeoutMs;
    }

    public void setApproveTimeoutMs(long approveTimeoutMs) {
        this.approveTimeoutMs = approveTimeoutMs;
    }

    @Override
    public Void prep(FlowContext<?> shared) {
        return null;
    }

    @Override
    public String exec(Void input) throws Exception {
        if (approveTimeoutMs > 0) {
            try {
                return decisionFuture.get(approveTimeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                currentState = State.REJECTED;
                reason = "Approval timeout after " + approveTimeoutMs + "ms";
                return "rejected";
            }
        }
        return decisionFuture.get(); // blocks until approved or rejected
    }

    @Override
    public String post(FlowContext<?> shared, Void prepRes, String execRes) {
        AuditSinks.emit(auditEvent(shared, "approval.decision")
                .put("decision", execRes)
                .put("approver", approver)
                .put("reason", reason)
                .build());
        return execRes; // "approved" or "rejected"
    }
}
