SET @agent_aside_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'agent_run' AND column_name = 'active_aside_session_id'
    ),
    'DO 0',
    'ALTER TABLE agent_run
       MODIFY active_session_id VARCHAR(32) GENERATED ALWAYS AS (
         CASE WHEN status IN (''QUEUED'', ''RUNNING'', ''WAITING_INPUT'')
              AND client_request_id NOT LIKE ''chat:aside:%'' THEN session_id ELSE NULL END
       ) STORED,
       ADD COLUMN active_aside_session_id VARCHAR(32) GENERATED ALWAYS AS (
         CASE WHEN status IN (''QUEUED'', ''RUNNING'', ''WAITING_INPUT'')
              AND client_request_id LIKE ''chat:aside:%'' THEN session_id ELSE NULL END
       ) STORED,
       ADD UNIQUE KEY uk_agent_active_aside_session (user_id, active_aside_session_id)'
);
PREPARE agent_aside_ddl FROM @agent_aside_ddl;
EXECUTE agent_aside_ddl;
DEALLOCATE PREPARE agent_aside_ddl;
