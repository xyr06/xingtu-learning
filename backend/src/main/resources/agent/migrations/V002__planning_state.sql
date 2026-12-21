CREATE TABLE IF NOT EXISTS agent_run_input (
    run_id CHAR(36) NOT NULL,
    question_id CHAR(36) NOT NULL,
    expected_version BIGINT NOT NULL,
    input_hash CHAR(64) NOT NULL,
    PRIMARY KEY (run_id, question_id),
    CONSTRAINT fk_agent_input_run FOREIGN KEY (run_id) REFERENCES agent_run(run_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS agent_profile_plan_settings (
    profile_id VARCHAR(32) NOT NULL PRIMARY KEY,
    course_id BIGINT NOT NULL,
    deadline DATE NOT NULL,
    daily_minutes INT NOT NULL,
    slots_json LONGTEXT NOT NULL,
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
