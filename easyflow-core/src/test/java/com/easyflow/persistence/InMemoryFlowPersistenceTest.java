package com.easyflow.persistence;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class InMemoryFlowPersistenceTest {

    @Test
    void testSaveAndLoad() {
        InMemoryFlowPersistence persistence = new InMemoryFlowPersistence();
        FlowState state = new FlowState("flow-1", "node-a", "next", null, null);
        FlowCheckpoint cp = new FlowCheckpoint(null, "flow-1", state);

        String id = persistence.save(cp);
        assertNotNull(id);
        assertEquals(id, cp.getCheckpointId());

        FlowCheckpoint loaded = persistence.load(id);
        assertNotNull(loaded);
        assertEquals("flow-1", loaded.getFlowId());
        assertEquals("node-a", loaded.getState().getCurrentNodeName());
    }

    @Test
    void testLoadNotFound() {
        InMemoryFlowPersistence persistence = new InMemoryFlowPersistence();
        assertNull(persistence.load("nonexistent"));
    }

    @Test
    void testDelete() {
        InMemoryFlowPersistence persistence = new InMemoryFlowPersistence();
        FlowState state = new FlowState("flow-1", "node-a", "next", null, null);
        FlowCheckpoint cp = new FlowCheckpoint(null, "flow-1", state);
        persistence.save(cp);

        assertEquals(1, persistence.listCheckpoints("flow-1").size());

        persistence.delete(cp.getCheckpointId());
        assertNull(persistence.load(cp.getCheckpointId()));
        assertTrue(persistence.listCheckpoints("flow-1").isEmpty());
    }

    @Test
    void testListCheckpoints() {
        InMemoryFlowPersistence persistence = new InMemoryFlowPersistence();

        FlowState state1 = new FlowState("flow-1", "node-a", "next", null, null);
        FlowState state2 = new FlowState("flow-1", "node-b", "approved", null, null);
        FlowState state3 = new FlowState("flow-2", "node-c", "next", null, null);

        persistence.save(new FlowCheckpoint(null, "flow-1", state1));
        persistence.save(new FlowCheckpoint(null, "flow-1", state2));
        persistence.save(new FlowCheckpoint(null, "flow-2", state3));

        assertEquals(2, persistence.listCheckpoints("flow-1").size());
        assertEquals(1, persistence.listCheckpoints("flow-2").size());
        assertTrue(persistence.listCheckpoints("flow-3").isEmpty());
    }
}
