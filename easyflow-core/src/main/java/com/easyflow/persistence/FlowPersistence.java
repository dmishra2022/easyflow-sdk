package com.easyflow.persistence;

import java.util.List;

/**
 * Pluggable persistence store for flow checkpoints.
 *
 * <p>Implementations can back checkpoints with a file system, database,
 * key-value store, or any other durable storage. The default
 * {@link InMemoryFlowPersistence} keeps checkpoints in memory only.</p>
 */
public interface FlowPersistence {

    /**
     * Save a checkpoint and return its assigned ID.
     */
    String save(FlowCheckpoint checkpoint);

    /**
     * Load a checkpoint by its ID. Returns {@code null} if not found.
     */
    FlowCheckpoint load(String checkpointId);

    /**
     * Delete a checkpoint by its ID.
     */
    void delete(String checkpointId);

    /**
     * List all checkpoint IDs for a given flow.
     */
    List<String> listCheckpoints(String flowId);
}
