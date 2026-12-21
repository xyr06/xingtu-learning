-- Custom subjects belong to the user's profile and have no public catalog ID.
SET @custom_course_ddl = IF(
    EXISTS (SELECT 1 FROM information_schema.columns
            WHERE table_schema = DATABASE() AND table_name = 'agent_profile_plan_settings'
              AND column_name = 'course_id' AND is_nullable = 'NO'),
    'ALTER TABLE agent_profile_plan_settings MODIFY COLUMN course_id BIGINT NULL',
    'DO 0'
);
PREPARE custom_course_ddl FROM @custom_course_ddl;
EXECUTE custom_course_ddl;
DEALLOCATE PREPARE custom_course_ddl;
