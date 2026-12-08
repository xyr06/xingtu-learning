SET @agent_weekend_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'agent_profile_plan_settings' AND column_name = 'weekend_minutes'
    ),
    'DO 0',
    'ALTER TABLE agent_profile_plan_settings ADD COLUMN weekend_minutes INT NULL AFTER daily_minutes'
);
PREPARE agent_weekend_ddl FROM @agent_weekend_ddl;
EXECUTE agent_weekend_ddl;
DEALLOCATE PREPARE agent_weekend_ddl;
