SET @agent_context_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'chat_message'
            AND column_name = 'create_time' AND datetime_precision < 6
    ),
    'ALTER TABLE chat_message MODIFY COLUMN create_time DATETIME(6) DEFAULT CURRENT_TIMESTAMP(6) COMMENT ''消息发送时间''',
    'DO 0'
);
PREPARE agent_context_ddl FROM @agent_context_ddl;
EXECUTE agent_context_ddl;
DEALLOCATE PREPARE agent_context_ddl;
