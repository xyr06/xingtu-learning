-- 星图私有资料库：资料主表与片段索引表。
-- 账号级隔离：所有读取路径都必须带 user_id 条件。
CREATE TABLE IF NOT EXISTS `agent_material` (
    `id` varchar(40) NOT NULL,
    `user_id` varchar(64) NOT NULL,
    `file_name` varchar(255) NOT NULL,
    `file_ext` varchar(16) NOT NULL,
    `byte_size` bigint NOT NULL,
    `checksum` char(64) NOT NULL,
    `title` varchar(255) NOT NULL,
    `course_name` varchar(100) DEFAULT NULL,
    `version` int NOT NULL DEFAULT 1,
    `status` varchar(20) NOT NULL,
    `failure_code` varchar(40) DEFAULT NULL,
    `failure_message` varchar(255) DEFAULT NULL,
    `summary` varchar(500) DEFAULT NULL,
    `segment_count` int NOT NULL DEFAULT 0,
    `char_count` int NOT NULL DEFAULT 0,
    `page_count` int NOT NULL DEFAULT 0,
    `replaces_id` varchar(40) DEFAULT NULL,
    `superseded_by` varchar(40) DEFAULT NULL,
    `done_time` datetime DEFAULT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_agent_material_user` (`user_id`, `create_time`),
    KEY `idx_agent_material_checksum` (`user_id`, `checksum`),
    KEY `idx_agent_material_status` (`user_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='星图私有资料库资料表';

CREATE TABLE IF NOT EXISTS `agent_material_segment` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `material_id` varchar(40) NOT NULL,
    `user_id` varchar(64) NOT NULL,
    `version` int NOT NULL,
    `seq` int NOT NULL,
    `page_no` int DEFAULT NULL,
    `heading` varchar(255) DEFAULT NULL,
    `locator` varchar(160) NOT NULL,
    `text` mediumtext NOT NULL,
    `char_count` int NOT NULL,
    `content_hash` char(64) NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_agent_segment_owner` (`user_id`, `material_id`),
    KEY `idx_agent_segment_material` (`material_id`, `seq`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='星图私有资料库片段索引';
