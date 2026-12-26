CREATE TABLE IF NOT EXISTS study_event (
 project_id VARCHAR(48) NOT NULL, event_id VARCHAR(96) NOT NULL, payload JSON NOT NULL,
 occurred_at DATETIME(6) NOT NULL, PRIMARY KEY(project_id,event_id)
);
CREATE TABLE IF NOT EXISTS generation_outbox (
 id VARCHAR(48) PRIMARY KEY, project_id VARCHAR(48) NOT NULL, input_rev BIGINT NOT NULL,
 dedupe_key CHAR(64) NOT NULL UNIQUE, payload JSON NOT NULL, state VARCHAR(20) NOT NULL,
 priority INT NOT NULL, attempts INT NOT NULL DEFAULT 0, lease_until DATETIME(6),
 next_at DATETIME(6) NOT NULL, KEY poll(state,next_at,priority)
);
