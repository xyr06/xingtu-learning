CREATE TABLE IF NOT EXISTS project_turn (
 owner_id VARCHAR(64) NOT NULL, project_id VARCHAR(48) NOT NULL, session_id VARCHAR(48) NOT NULL,
 request_id VARCHAR(96) NOT NULL, rev BIGINT NOT NULL, turn_json JSON NOT NULL,
 PRIMARY KEY(owner_id,request_id), KEY by_session(owner_id,session_id,rev)
);
