SET @agent_history_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'agent_run' AND column_name = 'history_cleared_at'
    ),
    'DO 0',
    'ALTER TABLE agent_run ADD COLUMN history_cleared_at DATETIME(6) NULL,
        ADD INDEX idx_agent_history_retention (history_cleared_at, updated_at, run_id)'
);
PREPARE agent_history_ddl FROM @agent_history_ddl;
EXECUTE agent_history_ddl;
DEALLOCATE PREPARE agent_history_ddl;
