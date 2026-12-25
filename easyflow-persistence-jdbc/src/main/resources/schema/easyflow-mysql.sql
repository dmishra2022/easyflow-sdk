-- EasyFlow JDBC persistence schema (MySQL / MariaDB)
CREATE TABLE IF NOT EXISTS easyflow_flow_checkpoints (
    checkpoint_id      VARCHAR(64)  NOT NULL PRIMARY KEY,
    flow_id            VARCHAR(128) NOT NULL,
    current_node_name  VARCHAR(256),
    last_action        VARCHAR(128),
    state_payload      MEDIUMBLOB   NOT NULL,
    started_at         BIGINT       NOT NULL,
    updated_at         BIGINT       NOT NULL,
    INDEX idx_easyflow_flow_checkpoints_flow_id (flow_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
