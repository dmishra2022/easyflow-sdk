package com.easyflow.persistence;

import com.easyflow.core.FlowContext;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * Serializable snapshot of a flow's execution state at a node boundary.
 *
 * <p>Captures enough information to pause a flow and resume it later from
 * the same point. All attributes stored in the {@link FlowContext} must be
 * {@link Serializable} for checkpointing to work.</p>
 */
public class FlowState implements Serializable {

    private static final long serialVersionUID = 1L;

    private String flowId;
    private String currentNodeName;
    private String lastAction;
    private FlowContext<Object> sharedContext;
    private List<String> executionHistory = new ArrayList<>();
    private long startedAt;
    private long updatedAt;

    public FlowState() {
    }

    public FlowState(String flowId, String currentNodeName, String lastAction,
                     FlowContext<Object> sharedContext, List<String> executionHistory) {
        this.flowId = flowId;
        this.currentNodeName = currentNodeName;
        this.lastAction = lastAction;
        this.sharedContext = sharedContext;
        this.executionHistory = executionHistory != null ? executionHistory : new ArrayList<>();
        this.startedAt = System.currentTimeMillis();
        this.updatedAt = System.currentTimeMillis();
    }

    public String getFlowId() {
        return flowId;
    }

    public void setFlowId(String flowId) {
        this.flowId = flowId;
    }

    public String getCurrentNodeName() {
        return currentNodeName;
    }

    public void setCurrentNodeName(String currentNodeName) {
        this.currentNodeName = currentNodeName;
    }

    public String getLastAction() {
        return lastAction;
    }

    public void setLastAction(String lastAction) {
        this.lastAction = lastAction;
    }

    public FlowContext<Object> getSharedContext() {
        return sharedContext;
    }

    public void setSharedContext(FlowContext<Object> sharedContext) {
        this.sharedContext = sharedContext;
    }

    public List<String> getExecutionHistory() {
        return executionHistory;
    }

    public void setExecutionHistory(List<String> executionHistory) {
        this.executionHistory = executionHistory;
    }

    public void addExecutionStep(String nodeName) {
        if (executionHistory == null) {
            executionHistory = new ArrayList<>();
        }
        executionHistory.add(nodeName);
        this.updatedAt = System.currentTimeMillis();
    }

    public long getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(long startedAt) {
        this.startedAt = startedAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }
}
