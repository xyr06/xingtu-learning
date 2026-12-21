CREATE TABLE IF NOT EXISTS agent_run (
    run_id CHAR(36) NOT NULL PRIMARY KEY,
    user_id VARCHAR(32) NOT NULL,
    session_id VARCHAR(32) NULL,
    client_request_id VARCHAR(64) NOT NULL,
    request_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL,
    version BIGINT NOT NULL DEFAULT 1,
    event_seq BIGINT NOT NULL DEFAULT 0,
    question_id CHAR(36) NULL,
    expires_at DATETIME(6) NOT NULL,
    lease_token CHAR(36) NULL,
    lease_until DATETIME(6) NULL,
    attempts INT NOT NULL DEFAULT 0,
    result_json LONGTEXT NULL,
    error_code VARCHAR(64) NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    active_session_id VARCHAR(32) GENERATED ALWAYS AS (
        CASE WHEN status IN ('QUEUED', 'RUNNING', 'WAITING_INPUT') THEN session_id ELSE NULL END
    ) STORED,
    UNIQUE KEY uk_agent_request (user_id, client_request_id),
    UNIQUE KEY uk_agent_active_session (user_id, active_session_id),
    KEY idx_agent_schedule (status, lease_until, expires_at, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_checkpoint (
    run_id CHAR(36) NOT NULL,
    sequence BIGINT NOT NULL,
    node VARCHAR(24) NOT NULL,
    schema_version INT NOT NULL,
    state_json LONGTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (run_id, sequence),
    CONSTRAINT fk_agent_checkpoint_run FOREIGN KEY (run_id) REFERENCES agent_run(run_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_event (
    run_id CHAR(36) NOT NULL,
    event_seq BIGINT NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    payload_json LONGTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (run_id, event_seq),
    CONSTRAINT fk_agent_event_run FOREIGN KEY (run_id) REFERENCES agent_run(run_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
