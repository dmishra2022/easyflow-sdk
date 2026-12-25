-- EasyFlow JDBC persistence schema (PostgreSQL)
CREATE TABLE IF NOT EXISTS easyflow_flow_checkpoints (
    checkpoint_id      VARCHAR(64)  PRIMARY KEY,
    flow_id            VARCHAR(128) NOT NULL,
    current_node_name  VARCHAR(256),
    last_action        VARCHAR(128),
    state_payload      BYTEA        NOT NULL,
    started_at         BIGINT       NOT NULL,
    updated_at         BIGINT       NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_easyflow_flow_checkpoints_flow_id
    ON easyflow_flow_checkpoints (flow_id, updated_at DESC);
