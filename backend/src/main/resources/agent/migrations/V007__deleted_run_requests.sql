CREATE TABLE IF NOT EXISTS agent_run_deleted_request (
    user_id VARCHAR(32) NOT NULL,
    request_key BINARY(32) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, request_key),
    KEY idx_agent_deleted_request_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
