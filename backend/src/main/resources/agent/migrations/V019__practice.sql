CREATE TABLE IF NOT EXISTS practice_instance (
 id VARCHAR(48) PRIMARY KEY, project_id VARCHAR(48) NOT NULL, owner_id VARCHAR(64) NOT NULL,
 unit_id VARCHAR(48), request_id VARCHAR(96) NOT NULL, fingerprint CHAR(64) NOT NULL,
 paper JSON NOT NULL, grading JSON NOT NULL, state_json JSON NOT NULL,
 UNIQUE KEY request_key(owner_id,request_id), UNIQUE KEY variant(project_id,fingerprint)
);
CREATE TABLE IF NOT EXISTS attempt_event (
 instance_id VARCHAR(48) NOT NULL, seq BIGINT NOT NULL, payload JSON NOT NULL,
 occurred_at DATETIME(6) NOT NULL, PRIMARY KEY(instance_id,seq)
);
CREATE TABLE IF NOT EXISTS mastery_evidence (
 project_id VARCHAR(48) NOT NULL, node_id VARCHAR(96) NOT NULL, instance_id VARCHAR(48) NOT NULL,
 rev BIGINT NOT NULL, evidence JSON NOT NULL, PRIMARY KEY(project_id,node_id,instance_id,rev)
);
