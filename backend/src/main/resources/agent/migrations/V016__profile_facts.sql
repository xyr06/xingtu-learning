CREATE TABLE IF NOT EXISTS project_fact (
 project_id VARCHAR(48) NOT NULL, fact_id VARCHAR(96) NOT NULL, rev BIGINT NOT NULL,
 fact JSON NOT NULL, PRIMARY KEY(project_id,fact_id,rev)
);
CREATE TABLE IF NOT EXISTS availability_rule (
 project_id VARCHAR(48) NOT NULL, rev BIGINT NOT NULL, calendar JSON NOT NULL, PRIMARY KEY(project_id,rev)
);
