package com.easyflow.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * In-memory implementation of {@link FlowPersistence}. Checkpoints are
 * kept in a {@link ConcurrentHashMap} and are lost when the JVM exits.
 * Useful for testing and single-node deployments.
 */
public class InMemoryFlowPersistence implements FlowPersistence {

    private final Map<String, FlowCheckpoint> checkpoints = new ConcurrentHashMap<>();
    private final Map<String, List<String>> flowCheckpoints = new ConcurrentHashMap<>();
    private final AtomicLong idGenerator = new AtomicLong(0);

    @Override
    public String save(FlowCheckpoint checkpoint) {
        String id = checkpoint.getCheckpointId() != null
                ? checkpoint.getCheckpointId()
                : "cp-" + idGenerator.incrementAndGet();
        checkpoint.setCheckpointId(id);
        checkpoints.put(id, checkpoint);

        flowCheckpoints.computeIfAbsent(checkpoint.getFlowId(), k -> new ArrayList<>())
                .add(id);
        return id;
    }

    @Override
    public FlowCheckpoint load(String checkpointId) {
        return checkpoints.get(checkpointId);
    }

    @Override
    public void delete(String checkpointId) {
        FlowCheckpoint cp = checkpoints.remove(checkpointId);
        if (cp != null) {
            List<String> ids = flowCheckpoints.get(cp.getFlowId());
            if (ids != null) {
                ids.remove(checkpointId);
            }
        }
    }

    @Override
    public List<String> listCheckpoints(String flowId) {
        List<String> ids = flowCheckpoints.get(flowId);
        return ids != null ? new ArrayList<>(ids) : List.of();
    }
}
