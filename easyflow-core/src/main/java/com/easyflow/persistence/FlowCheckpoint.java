package com.easyflow.persistence;

import java.io.Serializable;

/**
 * A named checkpoint that wraps a {@link FlowState} with metadata for
 * storage and retrieval.
 */
public class FlowCheckpoint implements Serializable {

    private static final long serialVersionUID = 1L;

    private String checkpointId;
    private String flowId;
    private FlowState state;
    private long createdAt;

    public FlowCheckpoint() {
    }

    public FlowCheckpoint(String checkpointId, String flowId, FlowState state) {
        this.checkpointId = checkpointId;
        this.flowId = flowId;
        this.state = state;
        this.createdAt = System.currentTimeMillis();
    }

    public String getCheckpointId() {
        return checkpointId;
    }

    public void setCheckpointId(String checkpointId) {
        this.checkpointId = checkpointId;
    }

    public String getFlowId() {
        return flowId;
    }

    public void setFlowId(String flowId) {
        this.flowId = flowId;
    }

    public FlowState getState() {
        return state;
    }

    public void setState(FlowState state) {
        this.state = state;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
