CREATE TABLE IF NOT EXISTS record_link (
 record_type VARCHAR(16) NOT NULL, record_id VARCHAR(32) NOT NULL, project_id VARCHAR(48) NOT NULL,
 day_id VARCHAR(48) NOT NULL, node_id VARCHAR(96) NOT NULL, source_ref JSON NOT NULL,
 archived BOOLEAN NOT NULL DEFAULT FALSE, due_on DATE,
 PRIMARY KEY(record_type,record_id), KEY by_project(project_id,day_id,node_id), KEY by_due(project_id,archived,due_on)
);
