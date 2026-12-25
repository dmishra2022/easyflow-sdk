package com.easyflow.persistence.jdbc;

import com.easyflow.persistence.FlowCheckpoint;
import com.easyflow.persistence.FlowPersistence;
import com.easyflow.persistence.FlowState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * JDBC-backed {@link FlowPersistence} that stores {@link FlowCheckpoint}s
 * in a single {@code easyflow_flow_checkpoints} table.
 *
 * <p>The flow state is serialized with standard Java serialization to a
 * {@code BLOB}/{@code BYTEA} column; the implementation targets H2 /
 * PostgreSQL / MySQL and uses column types compatible with all three via
 * the DDL in {@link #DEFAULT_SCHEMA_SQL}.</p>
 *
 * <p>Call {@link #initSchema()} once at application start to create the
 * table if it does not yet exist. The table is deliberately simple so a
 * DBA can inspect checkpoint rows directly.</p>
 */
public class JdbcFlowPersistence implements FlowPersistence {
    private static final Logger log = LoggerFactory.getLogger(JdbcFlowPersistence.class);

    /** CREATE TABLE IF NOT EXISTS DDL covering H2, PostgreSQL and MySQL. */
    public static final String DEFAULT_SCHEMA_SQL =
            "CREATE TABLE IF NOT EXISTS easyflow_flow_checkpoints ("
                    + " checkpoint_id VARCHAR(64) PRIMARY KEY,"
                    + " flow_id VARCHAR(128) NOT NULL,"
                    + " current_node_name VARCHAR(256),"
                    + " last_action VARCHAR(128),"
                    + " state_payload BLOB NOT NULL,"
                    + " started_at BIGINT NOT NULL,"
                    + " updated_at BIGINT NOT NULL"
                    + ")";

    /** Index that speeds up {@link #listCheckpoints(String)}. */
    public static final String DEFAULT_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_easyflow_flow_checkpoints_flow_id "
                    + " ON easyflow_flow_checkpoints (flow_id, updated_at DESC)";

    private final DataSource dataSource;
    private String tableName = "easyflow_flow_checkpoints";

    public JdbcFlowPersistence(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public String getTableName() { return tableName; }

    public JdbcFlowPersistence setTableName(String tableName) {
        this.tableName = tableName;
        return this;
    }

    /** Create the backing table and index if they do not already exist. */
    public void initSchema() {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute(DEFAULT_SCHEMA_SQL.replace("easyflow_flow_checkpoints", tableName));
            s.execute(DEFAULT_INDEX_SQL.replace("easyflow_flow_checkpoints", tableName));
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to initialise JDBC schema", e);
        }
    }

    @Override
    public String save(FlowCheckpoint checkpoint) {
        FlowState state = checkpoint.getState();
        String id = checkpoint.getCheckpointId();
        if (id == null || id.isBlank()) id = UUID.randomUUID().toString();

        String sql = "INSERT INTO " + tableName
                + " (checkpoint_id, flow_id, current_node_name, last_action,"
                + "  state_payload, started_at, updated_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.setString(2, state.getFlowId());
            ps.setString(3, state.getCurrentNodeName());
            ps.setString(4, state.getLastAction());
            ps.setBytes(5, serialize(state));
            ps.setLong(6, state.getStartedAt());
            ps.setLong(7, state.getUpdatedAt());
            ps.executeUpdate();
            log.debug("Saved checkpoint {} for flow {}", id, state.getFlowId());
            return id;
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to save checkpoint", e);
        }
    }

    @Override
    public FlowCheckpoint load(String checkpointId) {
        String sql = "SELECT flow_id, state_payload FROM " + tableName
                + " WHERE checkpoint_id = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, checkpointId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String flowId = rs.getString(1);
                FlowState state = deserialize(rs.getBytes(2));
                return new FlowCheckpoint(checkpointId, flowId, state);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to load checkpoint", e);
        }
    }

    @Override
    public void delete(String checkpointId) {
        String sql = "DELETE FROM " + tableName + " WHERE checkpoint_id = ?";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, checkpointId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to delete checkpoint", e);
        }
    }

    @Override
    public List<String> listCheckpoints(String flowId) {
        String sql = "SELECT checkpoint_id FROM " + tableName
                + " WHERE flow_id = ? ORDER BY updated_at DESC";
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, flowId);
            try (ResultSet rs = ps.executeQuery()) {
                List<String> ids = new ArrayList<>();
                while (rs.next()) ids.add(rs.getString(1));
                return ids;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Failed to list checkpoints", e);
        }
    }

    private static byte[] serialize(FlowState state) {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ObjectOutputStream oos = new ObjectOutputStream(baos)) {
            oos.writeObject(state);
            return baos.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize FlowState", e);
        }
    }

    private static FlowState deserialize(byte[] bytes) {
        try (ByteArrayInputStream bais = new ByteArrayInputStream(bytes);
             ObjectInputStream ois = new ObjectInputStream(bais)) {
            return (FlowState) ois.readObject();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to deserialize FlowState", e);
        }
    }
}
