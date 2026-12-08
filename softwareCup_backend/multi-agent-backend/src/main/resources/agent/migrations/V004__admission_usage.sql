CREATE TABLE IF NOT EXISTS agent_run_usage (
    run_id VARCHAR(36) NOT NULL PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    KEY idx_agent_usage_owner (user_id, created_at),
    KEY idx_agent_usage_expiry (created_at)
) ENGINE=InnoDB;

INSERT IGNORE INTO agent_run_usage(run_id, user_id, created_at)
SELECT run_id, user_id, created_at
FROM agent_run WHERE created_at > CURRENT_TIMESTAMP(6) - INTERVAL 24 HOUR;
