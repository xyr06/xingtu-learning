CREATE TABLE IF NOT EXISTS study_unit (
 id VARCHAR(48) NOT NULL, project_id VARCHAR(48) NOT NULL, day_id VARCHAR(48) NOT NULL,
 rev BIGINT NOT NULL, position_no INT NOT NULL, spec JSON NOT NULL,
 PRIMARY KEY(id,rev), UNIQUE KEY day_order(day_id,rev,position_no), KEY by_project(project_id,rev)
);
CREATE TABLE IF NOT EXISTS lesson_snapshot (
 unit_id VARCHAR(48) NOT NULL, rev BIGINT NOT NULL, input_hash CHAR(64) NOT NULL,
 blocks_json JSON NOT NULL, verified_at DATETIME(6) NOT NULL, PRIMARY KEY(unit_id,rev)
);
