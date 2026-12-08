CREATE TABLE IF NOT EXISTS agent_run_admission (
    lock_id TINYINT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;

INSERT IGNORE INTO agent_run_admission(lock_id) VALUES (1);
