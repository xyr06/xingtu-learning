CREATE TABLE IF NOT EXISTS learning_project (
 id VARCHAR(48) PRIMARY KEY, owner_id VARCHAR(64) NOT NULL, profile_id VARCHAR(32),
 title VARCHAR(255) NOT NULL, status VARCHAR(24) NOT NULL, timezone VARCHAR(64) NOT NULL,
 features JSON NOT NULL, version BIGINT NOT NULL, state_json JSON NOT NULL,
 update_time DATETIME(6) NOT NULL,
 UNIQUE KEY by_profile(owner_id,profile_id), KEY recent(owner_id,update_time,id),
 KEY by_status(owner_id,status,update_time,id)
);
INSERT INTO learning_project(id,owner_id,profile_id,title,status,timezone,features,version,state_json,update_time)
 SELECT CONCAT('legacy-',p.profile_id),p.user_id,p.profile_id,COALESCE(p.course_name,'历史项目'),
 'LEGACY','Asia/Shanghai',JSON_OBJECT(),0,JSON_OBJECT('goal',p.learning_goal),p.update_time
 FROM learning_profile p WHERE NOT EXISTS
 (SELECT 1 FROM learning_project x WHERE x.owner_id=CAST(p.user_id AS BINARY) AND x.profile_id=CAST(p.profile_id AS BINARY));
CREATE TABLE IF NOT EXISTS project_session (
 session_id VARCHAR(48) PRIMARY KEY, project_id VARCHAR(48) NOT NULL, owner_id VARCHAR(64) NOT NULL,
 scope VARCHAR(20) NOT NULL, unit_id VARCHAR(48), thread_id VARCHAR(48), title VARCHAR(255) NOT NULL,
 updated DATETIME(6) NOT NULL, deleted BOOLEAN DEFAULT FALSE, KEY history(owner_id,project_id,updated)
);
CREATE TABLE IF NOT EXISTS project_command (
 owner_id VARCHAR(64) NOT NULL, request_id VARCHAR(96) NOT NULL, project_id VARCHAR(48) NOT NULL,
 digest CHAR(64) NOT NULL, response JSON, created DATETIME(6) NOT NULL,
 PRIMARY KEY(owner_id,request_id)
);
CREATE TABLE IF NOT EXISTS project_revision (
 project_id VARCHAR(48) NOT NULL, rev BIGINT NOT NULL, kind VARCHAR(32) NOT NULL,
 snapshot JSON NOT NULL, created DATETIME(6) NOT NULL, PRIMARY KEY(project_id,rev)
);
