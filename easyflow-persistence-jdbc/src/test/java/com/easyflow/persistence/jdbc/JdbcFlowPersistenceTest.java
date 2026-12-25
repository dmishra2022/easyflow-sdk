package com.easyflow.persistence.jdbc;

import com.easyflow.core.FlowContext;
import com.easyflow.persistence.FlowCheckpoint;
import com.easyflow.persistence.FlowState;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JdbcFlowPersistenceTest {

    private JdbcFlowPersistence persistence;

    @BeforeEach
    void setUp() {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:ef-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        ds.setUser("sa");
        persistence = new JdbcFlowPersistence(ds);
        persistence.initSchema();
    }

    private FlowCheckpoint sampleCheckpoint(String flowId, String nodeName) {
        FlowContext<Object> ctx = new FlowContext<>(null);
        ctx.setAttribute("k", "v");
        FlowState state = new FlowState(flowId, nodeName, "default", ctx, List.of(nodeName));
        return new FlowCheckpoint(null, flowId, state);
    }

    @Test
    void savesAndLoadsCheckpointRoundTrip() {
        FlowCheckpoint cp = sampleCheckpoint("flow-A", "nodeOne");
        String id = persistence.save(cp);
        assertNotNull(id);

        FlowCheckpoint loaded = persistence.load(id);
        assertNotNull(loaded);
        assertEquals("flow-A", loaded.getFlowId());
        assertEquals("nodeOne", loaded.getState().getCurrentNodeName());
        assertEquals("v", loaded.getState().getSharedContext().getAttribute("k"));
    }

    @Test
    void listsCheckpointsForFlow() {
        persistence.save(sampleCheckpoint("flow-A", "n1"));
        persistence.save(sampleCheckpoint("flow-A", "n2"));
        persistence.save(sampleCheckpoint("flow-B", "n1"));

        List<String> aIds = persistence.listCheckpoints("flow-A");
        assertEquals(2, aIds.size());

        List<String> bIds = persistence.listCheckpoints("flow-B");
        assertEquals(1, bIds.size());
    }

    @Test
    void deleteRemovesCheckpoint() {
        String id = persistence.save(sampleCheckpoint("flow-X", "n1"));
        assertNotNull(persistence.load(id));
        persistence.delete(id);
        assertNull(persistence.load(id));
    }

    @Test
    void loadMissingReturnsNull() {
        assertNull(persistence.load("does-not-exist"));
    }
}
