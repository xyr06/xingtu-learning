-- 账号级 Agent 模型凭据。
-- 只保存经主密钥 AES-GCM 加密后的整条 Key（key_cipher）与可回显的掩码（key_masked）。
-- 主密钥来自服务端配置（agent.credential.master-key），不落库、不随业务备份导出。
CREATE TABLE IF NOT EXISTS `agent_model_credential` (
    `user_id` varchar(64) NOT NULL,
    `provider` varchar(40) NOT NULL,
    `model` varchar(120) NOT NULL,
    `base_url` varchar(255) DEFAULT NULL,
    `key_cipher` varchar(2048) NOT NULL,
    `key_masked` varchar(64) NOT NULL,
    `key_version` int NOT NULL DEFAULT 1,
    `status` varchar(20) NOT NULL,
    `last_test_code` varchar(40) DEFAULT NULL,
    `last_test_time` datetime DEFAULT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='账号级 Agent 模型凭据（加密）';
