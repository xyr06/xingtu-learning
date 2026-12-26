package com.a3.multi_agent_backend.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * Non-destructive schema bootstrap for local/demo environments.
 * It creates missing tables and appends newly required columns, while keeping existing data intact.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DatabaseSchemaInitializer implements ApplicationRunner {

    private final DataSource dataSource;

    public DatabaseSchemaInitializer(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection connection = dataSource.getConnection()) {
            createTables(connection);
            addMissingColumns(connection);
        } catch (SQLException e) {
            if (isConnectionFailure(e)) {
                // Remote databases can briefly reject or reset a connection during startup.
                // Keep the application available; normal requests will retry through HikariCP.
                log.warn(
                        "Database schema initialization skipped because the database is temporarily unavailable: {}",
                        e.getMessage()
                );
                return;
            }
            throw new IllegalStateException("Database schema initialization failed", e);
        }
    }

    private boolean isConnectionFailure(SQLException exception) {
        SQLException current = exception;
        while (current != null) {
            String sqlState = current.getSQLState();
            if (sqlState != null && sqlState.startsWith("08")) {
                return true;
            }
            current = current.getNextException();
        }
        return false;
    }

    private void createTables(Connection connection) throws SQLException {
        List<String> ddlList = List.of(
                """
                CREATE TABLE IF NOT EXISTS study_resource_bundle (
                    bundle_id varchar(32) NOT NULL,
                    user_id varchar(32) NOT NULL,
                    profile_id varchar(32) NOT NULL,
                    path_id varchar(32) NOT NULL,
                    payload_json mediumtext NOT NULL,
                    created_at datetime(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
                    PRIMARY KEY (bundle_id),
                    KEY idx_study_resource_profile (user_id, profile_id, created_at)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """,
                """
                CREATE TABLE IF NOT EXISTS `user` (
                    `id` varchar(32) NOT NULL COMMENT '用户唯一ID',
                    `mobile` varchar(20) NOT NULL COMMENT '手机号',
                    `password` varchar(100) NOT NULL COMMENT '密码',
                    `nickname` varchar(50) DEFAULT NULL COMMENT '用户昵称',
                    `avatar` varchar(255) DEFAULT NULL COMMENT '头像URL',
                    `birth_date` date DEFAULT NULL COMMENT '出生日期',
                    `gender` varchar(20) DEFAULT NULL COMMENT '性别',
                    `province` varchar(50) DEFAULT NULL COMMENT '省份',
                    `city` varchar(50) DEFAULT NULL COMMENT '城市或区',
                    `school_stage` varchar(50) DEFAULT NULL COMMENT '学段',
                    `school_name` varchar(100) DEFAULT NULL COMMENT '学校名称',
                    `grade` varchar(50) DEFAULT NULL COMMENT '年级',
                    `major` varchar(100) DEFAULT NULL COMMENT '专业',
                    `available_study_hours` int DEFAULT NULL COMMENT '日可投入学习小时数',
                    `available_study_minutes` int DEFAULT NULL COMMENT '日可投入学习分钟数',
                    `available_study_time` varchar(100) DEFAULT NULL COMMENT '日可投入学习时间',
                    `learning_preference` text COMMENT '长期学习偏好，JSON数组字符串',
                    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '注册时间',
                    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_mobile` (`mobile`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `learning_profile` (
                    `profile_id` varchar(32) NOT NULL COMMENT '学习画像ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `course_name` varchar(100) DEFAULT NULL COMMENT '课程名称',
                    `major` varchar(100) DEFAULT NULL COMMENT '专业',
                    `grade` varchar(50) DEFAULT NULL COMMENT '年级',
                    `learning_goal` varchar(255) DEFAULT NULL COMMENT '学习目标',
                    `foundation_level` varchar(50) DEFAULT NULL COMMENT '基础水平',
                    `learning_history` text COMMENT '学习经历',
                    `weak_points` text COMMENT '薄弱点(JSON数组字符串)',
                    `cognitive_style` varchar(255) DEFAULT NULL COMMENT '认知风格',
                    `error_preference` text COMMENT '易错偏好(JSON数组字符串)',
                    `resource_preference` text COMMENT '资源偏好(JSON数组字符串)',
                    `available_time` varchar(100) DEFAULT NULL COMMENT '可投入时间',
                    `is_current` tinyint NOT NULL DEFAULT 1 COMMENT '是否当前画像：1是，0否',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`profile_id`),
                    KEY `idx_user_id` (`user_id`),
                    KEY `idx_user_current` (`user_id`, `is_current`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习画像表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `learning_profile_version` (
                    `version_id` varchar(32) NOT NULL COMMENT '画像版本ID',
                    `task_id` varchar(32) NOT NULL COMMENT '阶段任务ID',
                    `profile_id` varchar(32) NOT NULL COMMENT '当前画像ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `version` int NOT NULL COMMENT '任务内画像版本号',
                    `title` varchar(100) NOT NULL COMMENT '画像标题',
                    `source` varchar(30) NOT NULL COMMENT 'build/update',
                    `snapshot_json` longtext NOT NULL COMMENT '确认导入时的完整画像JSON',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '确认导入时间',
                    PRIMARY KEY (`version_id`),
                    UNIQUE KEY `uk_task_version` (`task_id`, `version`),
                    KEY `idx_profile_version` (`profile_id`, `version`),
                    KEY `idx_user_task` (`user_id`, `task_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='已确认学习画像版本表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `chat_session` (
                    `id` varchar(32) NOT NULL COMMENT '会话ID主键',
                    `user_id` varchar(32) NOT NULL COMMENT '归属用户ID',
                    `title` varchar(100) NOT NULL COMMENT '会话标题',
                    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后更新时间',
                    PRIMARY KEY (`id`),
                    KEY `idx_user_id` (`user_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='历史会话表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `chat_tcp_practice` (
                    session_id varchar(32) NOT NULL,
                    user_id varchar(32) NOT NULL,
                    stage varchar(20) NOT NULL,
                    answer bigint DEFAULT NULL,
                    wrong_answer bigint DEFAULT NULL,
                    hint_used boolean NOT NULL DEFAULT FALSE,
                    note_id varchar(32) DEFAULT NULL,
                    mistake_id varchar(32) DEFAULT NULL,
                    review_date date DEFAULT NULL,
                    PRIMARY KEY (session_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                """,
                """
                CREATE TABLE IF NOT EXISTS `chat_message` (
                    `id` varchar(32) NOT NULL COMMENT '消息ID主键',
                    `session_id` varchar(32) NOT NULL COMMENT '所属会话ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `role` varchar(20) NOT NULL COMMENT '角色标识',
                    `content` text NOT NULL COMMENT '聊天内容',
                    `event_id` varchar(64) DEFAULT NULL COMMENT '智能体追问事件ID',
                    `qa_result_json` text DEFAULT NULL COMMENT '原生答疑来源与引用',
                    `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '消息发送时间',
                    PRIMARY KEY (`id`),
                    KEY `idx_session_id_time` (`session_id`, `create_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天消息明细表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `stage_task` (
                    `task_id` varchar(32) NOT NULL COMMENT '阶段任务ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `title` varchar(100) NOT NULL COMMENT '任务标题',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `profile_id` varchar(32) NOT NULL COMMENT '唯一画像ID',
                    `path_id` varchar(32) DEFAULT NULL COMMENT '当前学习路径ID',
                    `path_start_date` date DEFAULT NULL COMMENT '路径计划开始日期',
                    `path_end_date` date DEFAULT NULL COMMENT '路径计划结束日期',
                    `planned_days` int DEFAULT NULL COMMENT '路径计划天数',
                    `status` varchar(30) NOT NULL DEFAULT 'active' COMMENT 'active/completed/archived',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`task_id`),
                    UNIQUE KEY `uk_stage_task_profile` (`profile_id`),
                    KEY `idx_stage_task_user_status` (`user_id`, `status`, `update_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='阶段任务表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `chat_artifact` (
                    `artifact_id` varchar(32) NOT NULL COMMENT '聊天产物ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `session_id` varchar(32) NOT NULL COMMENT '会话ID',
                    `message_id` varchar(32) NOT NULL COMMENT '助手消息ID',
                    `artifact_type` varchar(30) NOT NULL COMMENT 'profile/path',
                    `operation_type` varchar(30) NOT NULL COMMENT 'build/update',
                    `target_task_id` varchar(32) DEFAULT NULL COMMENT '目标阶段任务ID',
                    `payload_json` longtext NOT NULL COMMENT '待导入JSON',
                    `status` varchar(30) NOT NULL DEFAULT 'draft' COMMENT 'draft/imported',
                    `imported_entity_id` varchar(32) DEFAULT NULL COMMENT '导入后的实体ID',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`artifact_id`),
                    UNIQUE KEY `uk_chat_artifact_message` (`message_id`),
                    KEY `idx_chat_artifact_user_status` (`user_id`, `status`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='聊天智能体产物草稿表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `learning_path` (
                    `path_id` varchar(32) NOT NULL COMMENT '学习路径ID',
                    `profile_id` varchar(32) NOT NULL COMMENT '学习画像ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `course_name` varchar(100) DEFAULT NULL COMMENT '课程名称',
                    `status` varchar(30) NOT NULL DEFAULT 'active' COMMENT '路径状态',
                    `overview` text NOT NULL COMMENT '学习路径摘要',
                    `start_date` date NOT NULL COMMENT '计划开始日期',
                    `end_date` date NOT NULL COMMENT '计划结束日期',
                    `planned_days` int DEFAULT NULL COMMENT '计划天数',
                    `version` int NOT NULL DEFAULT 1 COMMENT '路径版本号',
                    `source` varchar(30) DEFAULT 'agent' COMMENT '生成来源',
                    `is_current` tinyint NOT NULL DEFAULT 1 COMMENT '是否当前路径',
                    `raw_agent_result` longtext COMMENT '智能体原始返回',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`path_id`),
                    KEY `idx_user_id` (`user_id`),
                    KEY `idx_profile_id` (`profile_id`),
                    KEY `idx_user_current` (`user_id`, `is_current`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习路径主表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `learning_path_milestone` (
                    `milestone_id` varchar(32) NOT NULL COMMENT '路径节点ID',
                    `path_id` varchar(32) NOT NULL COMMENT '学习路径ID',
                    `client_key` varchar(100) DEFAULT NULL COMMENT '智能体临时关联键',
                    `type` varchar(30) NOT NULL COMMENT '节点类型',
                    `title` varchar(100) NOT NULL COMMENT '节点标题',
                    `target` text NOT NULL COMMENT '节点目标',
                    `plan_date` date NOT NULL COMMENT '计划完成日期',
                    `color` varchar(20) DEFAULT NULL COMMENT '前端展示颜色',
                    `sort_order` int NOT NULL DEFAULT 0 COMMENT '排序序号',
                    `status` varchar(30) NOT NULL DEFAULT 'todo' COMMENT '节点状态',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`milestone_id`),
                    KEY `idx_path_id` (`path_id`),
                    KEY `idx_path_sort` (`path_id`, `sort_order`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习路径阶段节点表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `daily_plan` (
                    `daily_plan_id` varchar(32) NOT NULL COMMENT '每日计划ID',
                    `path_id` varchar(32) NOT NULL COMMENT '学习路径ID',
                    `milestone_id` varchar(32) DEFAULT NULL COMMENT '关联路径节点ID',
                    `plan_date` date NOT NULL COMMENT '计划日期',
                    `title` varchar(150) NOT NULL COMMENT '每日计划标题',
                    `knowledge_point` varchar(255) NOT NULL COMMENT '核心知识点',
                    `tasks` text COMMENT '任务清单，JSON数组字符串',
                    `estimated_minutes` int DEFAULT NULL COMMENT '预计学习时长',
                    `expected_outcome` varchar(500) DEFAULT NULL COMMENT '当日预期学习成果',
                    `resource_suggestions` text COMMENT '资源生成建议，JSON数组字符串',
                    `status` varchar(30) NOT NULL DEFAULT 'todo' COMMENT '计划状态',
                    `sort_order` int NOT NULL DEFAULT 0 COMMENT '当日排序',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`daily_plan_id`),
                    KEY `idx_path_id` (`path_id`),
                    KEY `idx_milestone_id` (`milestone_id`),
                    KEY `idx_path_date` (`path_id`, `plan_date`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='每日学习计划表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `daily_plan_feedback` (
                    `feedback_id` varchar(32) NOT NULL COMMENT '反馈ID',
                    `daily_plan_id` varchar(32) NOT NULL COMMENT '每日计划ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `completion_rate` int NOT NULL DEFAULT 0 COMMENT '完成比例：0-100',
                    `quality` varchar(30) DEFAULT NULL COMMENT '完成质量',
                    `feedback` text COMMENT '用户补充反馈',
                    `difficulty` varchar(30) DEFAULT NULL COMMENT '主观难度',
                    `actual_minutes` int DEFAULT NULL COMMENT '实际用时',
                    `completed_at` datetime DEFAULT NULL COMMENT '完成时间',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`feedback_id`),
                    KEY `idx_daily_plan_id` (`daily_plan_id`),
                    KEY `idx_user_id` (`user_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='每日计划完成反馈表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `study_note` (
                    `note_id` varchar(32) NOT NULL COMMENT '笔记ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `daily_plan_id` varchar(32) DEFAULT NULL COMMENT '关联每日计划ID',
                    `record_date` date NOT NULL COMMENT '记录日期',
                    `title` varchar(100) NOT NULL COMMENT '笔记标题',
                    `content` text NOT NULL COMMENT '笔记正文',
                    `images` longtext COMMENT '图片地址JSON数组',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`note_id`),
                    KEY `idx_study_note_user_date` (`user_id`, `record_date`, `create_time`),
                    KEY `idx_study_note_daily_plan` (`daily_plan_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习笔记表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `mistake_record` (
                    `mistake_id` varchar(32) NOT NULL COMMENT '错题记录ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `daily_plan_id` varchar(32) DEFAULT NULL COMMENT '关联每日计划ID',
                    `record_date` date NOT NULL COMMENT '记录日期',
                    `knowledge_point` varchar(100) NOT NULL COMMENT '知识点',
                    `error_point` varchar(500) NOT NULL COMMENT '易错点',
                    `question` text NOT NULL COMMENT '题目内容',
                    `analysis` text NOT NULL COMMENT '题目解析',
                    `images` longtext COMMENT '图片地址JSON数组',
                    `source_type` varchar(30) DEFAULT NULL COMMENT '来源类型：practice_import/manual/agent',
                    `source_answer_id` varchar(32) DEFAULT NULL COMMENT '来源练习答题记录ID，用于导入幂等',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`mistake_id`),
                    UNIQUE KEY `uk_mistake_user_source_answer` (`user_id`, `source_answer_id`),
                    KEY `idx_mistake_user_date` (`user_id`, `record_date`, `create_time`),
                    KEY `idx_mistake_daily_plan` (`daily_plan_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='错题记录表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `course_knowledge_graph` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT 'v1' COMMENT '课程版本',
                    `graph_json` longtext NOT NULL COMMENT '课程知识图谱完整JSON',
                    `source_type` varchar(50) DEFAULT 'agent' COMMENT '来源',
                    `is_current` tinyint DEFAULT 1 COMMENT '是否当前版本',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_course_version` (`course_name`, `course_version`),
                    KEY `idx_course_current` (`course_name`, `is_current`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程知识图谱表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `course_chapter` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT 'v1' COMMENT '课程版本',
                    `chapter_no` int NOT NULL COMMENT '章节编号',
                    `chapter_title` varchar(200) NOT NULL COMMENT '章节标题',
                    `chapter_summary` text COMMENT '章节摘要',
                    `sort_order` int DEFAULT 0 COMMENT '排序',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_course_chapter` (`course_name`, `course_version`, `chapter_no`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程章节表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `course_knowledge_point` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `knowledge_point_id` varchar(100) NOT NULL COMMENT '知识点业务ID',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT 'v1' COMMENT '课程版本',
                    `chapter_no` int NOT NULL COMMENT '章节编号',
                    `chapter_title` varchar(200) DEFAULT NULL COMMENT '章节标题',
                    `name` varchar(200) NOT NULL COMMENT '知识点名称',
                    `summary` text COMMENT '知识点说明',
                    `difficulty` varchar(20) DEFAULT NULL COMMENT '难度',
                    `importance` varchar(20) DEFAULT NULL COMMENT '重要性',
                    `common_mistakes` text COMMENT '常见易错点，JSON数组字符串',
                    `resource_types` text COMMENT '推荐资源类型，JSON数组字符串',
                    `raw_json` text COMMENT '智能体返回的原始知识点JSON',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_knowledge_point` (`course_name`, `course_version`, `name`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程知识点表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `knowledge_prerequisite` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT 'v1' COMMENT '课程版本',
                    `knowledge_point_name` varchar(200) NOT NULL COMMENT '当前知识点',
                    `prerequisite_name` varchar(200) NOT NULL COMMENT '先修知识点',
                    `relation_type` varchar(50) DEFAULT 'prerequisite' COMMENT '关系类型',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_pre_relation` (`course_name`, `course_version`, `knowledge_point_name`, `prerequisite_name`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识点先修关系表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `question_bank` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `question_id` varchar(100) NOT NULL COMMENT '题目业务ID',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT 'v1' COMMENT '课程版本',
                    `chapter_no` int DEFAULT NULL COMMENT '章节编号',
                    `chapter_title` varchar(200) DEFAULT NULL COMMENT '章节标题',
                    `question_type` varchar(50) DEFAULT NULL COMMENT '题型',
                    `difficulty` varchar(20) DEFAULT NULL COMMENT '难度',
                    `question_text` text NOT NULL COMMENT '题干',
                    `answer` text COMMENT '答案',
                    `analysis` text COMMENT '解析',
                    `common_error_reason` text COMMENT '常见错因',
                    `suitable_for` text COMMENT '适用场景，JSON数组字符串',
                    `raw_json` text COMMENT '智能体返回原始JSON',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_question` (`course_name`, `course_version`, `question_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题库表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `question_knowledge_mapping` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT 'v1' COMMENT '课程版本',
                    `question_id` varchar(100) NOT NULL COMMENT '题目业务ID',
                    `knowledge_point_name` varchar(200) NOT NULL COMMENT '知识点名称',
                    `mapping_confidence` decimal(5,2) DEFAULT 1.00 COMMENT '映射置信度',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_question_kp` (`course_name`, `course_version`, `question_id`, `knowledge_point_name`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目知识点映射表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `resource_material` (
                    `material_id` varchar(32) NOT NULL COMMENT '资料ID',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `title` varchar(200) NOT NULL COMMENT '资料标题',
                    `material_type` varchar(30) NOT NULL COMMENT 'pdf/docx/doc/image/text',
                    `source_type` varchar(50) DEFAULT 'admin_upload' COMMENT '来源类型',
                    `category` varchar(50) DEFAULT 'exam' COMMENT '资料分类：exam/final/special/chapter/textbook',
                    `file_name` varchar(255) DEFAULT NULL COMMENT '原始文件名',
                    `file_path` varchar(500) DEFAULT NULL COMMENT '本地文件路径',
                    `file_url` varchar(500) DEFAULT NULL COMMENT '文件访问URL',
                    `parse_status` varchar(30) NOT NULL DEFAULT 'pending' COMMENT 'pending/parsed/failed',
                    `parse_message` text COMMENT '解析状态说明',
                    `raw_text` longtext COMMENT '抽取出的全文或OCR文本',
                    `prompt_context` longtext COMMENT '管理员补充Prompt或切片上下文',
                    `model_input` longtext COMMENT '解析模型输入',
                    `model_output` longtext COMMENT '解析模型输出',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`material_id`),
                    KEY `idx_material_course` (`course_name`, `category`, `create_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公共资料库'
                """,
                """
                CREATE TABLE IF NOT EXISTS `article` (
                    `article_id` varchar(32) NOT NULL COMMENT '文章ID',
                    `article_no` varchar(40) NOT NULL COMMENT '文章编号',
                    `title` varchar(200) NOT NULL COMMENT '文章标题',
                    `content` longtext NOT NULL COMMENT '文章内容',
                    `type` varchar(50) NOT NULL COMMENT '文章分类',
                    `image_url` varchar(500) DEFAULT NULL COMMENT '图片访问URL',
                    `image_object_key` varchar(255) DEFAULT NULL COMMENT '对象存储Key',
                    `image_file_name` varchar(255) DEFAULT NULL COMMENT '原始图片文件名',
                    `image_path` varchar(500) DEFAULT NULL COMMENT '本地兜底图片路径',
                    `image_content_type` varchar(100) DEFAULT NULL COMMENT '图片Content-Type',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`article_id`),
                    UNIQUE KEY `uk_article_no` (`article_no`),
                    KEY `idx_article_type` (`type`, `update_time`),
                    FULLTEXT KEY `ft_article_text` (`title`, `content`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章管理表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `learning_resource` (
                    `resource_id` varchar(32) NOT NULL COMMENT '学习资源ID',
                    `course_name` varchar(100) NOT NULL COMMENT '所属科目',
                    `title` varchar(200) NOT NULL COMMENT '资源名称',
                    `resource_type` varchar(30) NOT NULL DEFAULT 'video' COMMENT '资源类型，当前固定video',
                    `category` varchar(50) NOT NULL DEFAULT '学习视频' COMMENT '资源分类',
                    `file_name` varchar(255) NOT NULL COMMENT '原始文件名',
                    `file_url` varchar(1000) NOT NULL COMMENT 'OSS公开访问地址',
                    `object_key` varchar(500) NOT NULL COMMENT 'OSS对象Key',
                    `content_type` varchar(100) NOT NULL COMMENT '文件Content-Type',
                    `file_size` bigint NOT NULL DEFAULT 0 COMMENT '文件大小（字节）',
                    `status` varchar(20) NOT NULL DEFAULT 'published' COMMENT 'published/hidden',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`resource_id`),
                    KEY `idx_learning_resource_list` (`status`, `course_name`, `update_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习资源表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `subject_knowledge_point` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT 'primary key',
                    `course_name` varchar(100) NOT NULL COMMENT 'course name',
                    `knowledge_point` varchar(200) NOT NULL COMMENT 'knowledge point',
                    `normalized_key` varchar(200) NOT NULL COMMENT 'normalized lookup key',
                    `source` varchar(30) NOT NULL DEFAULT 'model' COMMENT 'model/manual/imported',
                    `model_reason` varchar(1000) DEFAULT NULL COMMENT 'model validation reason',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_subject_knowledge_point` (`course_name`, `normalized_key`),
                    KEY `idx_subject_knowledge_course` (`course_name`, `update_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='subject knowledge point cache'
                """,
                """
                CREATE TABLE IF NOT EXISTS `question_set` (
                    `set_id` varchar(32) NOT NULL COMMENT '题集ID',
                    `material_id` varchar(32) DEFAULT NULL COMMENT '来源资料ID',
                    `user_id` varchar(32) DEFAULT NULL COMMENT '个性化题集所属用户',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `title` varchar(200) NOT NULL COMMENT '题集标题',
                    `set_type` varchar(50) NOT NULL DEFAULT 'comprehensive' COMMENT 'postgraduate/final/special/comprehensive/generated',
                    `scope` varchar(20) NOT NULL DEFAULT 'public' COMMENT 'public/mine',
                    `difficulty` varchar(30) DEFAULT NULL COMMENT '难度',
                    `question_count` int NOT NULL DEFAULT 0 COMMENT '题目数量',
                    `knowledge_points` longtext COMMENT '知识点JSON数组',
                    `summary` text COMMENT '题集简介',
                    `export_formats` varchar(100) DEFAULT 'pdf,docx' COMMENT '可导出格式',
                    `source_name` varchar(100) DEFAULT '管理员上传' COMMENT '来源名称',
                    `model_trace` longtext COMMENT '生成或解析模型过程',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`set_id`),
                    KEY `idx_question_set_course` (`course_name`, `scope`, `set_type`, `update_time`),
                    KEY `idx_question_set_material` (`material_id`),
                    KEY `idx_question_set_user` (`user_id`, `update_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题集库'
                """,
                """
                CREATE TABLE IF NOT EXISTS `question_item` (
                    `question_item_id` varchar(32) NOT NULL COMMENT '题目ID',
                    `display_order` int NOT NULL DEFAULT 0 COMMENT '题集内题目顺序',
                    `question_no` varchar(80) DEFAULT NULL COMMENT '原试卷题号',
                    `section_key` varchar(80) DEFAULT NULL COMMENT '标准化大题标识',
                    `set_id` varchar(32) DEFAULT NULL COMMENT '所属题集ID',
                    `material_id` varchar(32) DEFAULT NULL COMMENT '来源资料ID',
                    `user_id` varchar(32) DEFAULT NULL COMMENT '个性化题目所属用户',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `chapter_title` varchar(200) DEFAULT NULL COMMENT '章节',
                    `question_type` varchar(50) NOT NULL DEFAULT 'subjective' COMMENT 'single/multiple/judge/fill/subjective',
                    `difficulty` varchar(30) DEFAULT NULL COMMENT '难度',
                    `stem` longtext NOT NULL COMMENT '题干',
                    `options_json` longtext COMMENT '选项JSON数组',
                    `answer` longtext COMMENT '标准答案',
                    `analysis` longtext COMMENT '解析',
                    `knowledge_points` longtext COMMENT '知识点JSON数组',
                    `image_urls` longtext COMMENT '题目图片JSON数组',
                    `source_type` varchar(50) DEFAULT 'public' COMMENT 'public/generated/imported',
                    `raw_json` longtext COMMENT '模型或解析原始JSON',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`question_item_id`),
                    KEY `idx_question_item_set` (`set_id`),
                    KEY `idx_question_item_material` (`material_id`),
                    KEY `idx_question_item_course` (`course_name`, `question_type`, `create_time`),
                    FULLTEXT KEY `ft_question_item_text` (`stem`, `analysis`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目库'
                """,
                """
                CREATE TABLE IF NOT EXISTS `question_image` (
                    `image_id` varchar(32) NOT NULL COMMENT '图片ID',
                    `question_item_id` varchar(32) DEFAULT NULL COMMENT '题目ID',
                    `material_id` varchar(32) DEFAULT NULL COMMENT '资料ID',
                    `image_url` varchar(500) NOT NULL COMMENT '图片地址',
                    `caption` varchar(500) DEFAULT NULL COMMENT '图片说明',
                    `ocr_text` longtext COMMENT 'OCR文本',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (`image_id`),
                    KEY `idx_question_image_question` (`question_item_id`),
                    KEY `idx_question_image_material` (`material_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目图片表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `article` (
                    `article_id` varchar(32) NOT NULL COMMENT '文章ID',
                    `article_no` varchar(40) NOT NULL COMMENT '文章编号',
                    `title` varchar(200) NOT NULL COMMENT '文章标题',
                    `content` longtext NOT NULL COMMENT '文章内容',
                    `type` varchar(50) NOT NULL COMMENT '文章分类',
                    `image_url` varchar(500) DEFAULT NULL COMMENT '图片访问URL',
                    `image_object_key` varchar(255) DEFAULT NULL COMMENT '对象存储Key',
                    `image_file_name` varchar(255) DEFAULT NULL COMMENT '原始图片文件名',
                    `image_path` varchar(500) DEFAULT NULL COMMENT '本地兜底图片路径',
                    `image_content_type` varchar(100) DEFAULT NULL COMMENT '图片Content-Type',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`article_id`),
                    UNIQUE KEY `uk_article_no` (`article_no`),
                    KEY `idx_article_type` (`type`, `update_time`),
                    FULLTEXT KEY `ft_article_text` (`title`, `content`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文章管理表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `user_question_library` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `question_item_id` varchar(32) DEFAULT NULL COMMENT '题目ID',
                    `set_id` varchar(32) DEFAULT NULL COMMENT '题集ID',
                    `relation_type` varchar(30) NOT NULL COMMENT 'favorite/download/generated/wrong',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_user_question_relation` (`user_id`, `relation_type`, `question_item_id`, `set_id`),
                    KEY `idx_user_question_library` (`user_id`, `relation_type`, `create_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户我的题库关系表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `practice_session` (
                    `session_id` varchar(32) NOT NULL COMMENT '练习会话ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `title` varchar(200) NOT NULL COMMENT '练习标题',
                    `purpose` varchar(500) DEFAULT NULL COMMENT '练习目标',
                    `source_mode` varchar(50) DEFAULT 'hybrid' COMMENT 'rag/generated/hybrid',
                    `knowledge_points` longtext COMMENT '知识点JSON数组',
                    `question_ids` longtext COMMENT '题目ID JSON数组',
                    `status` varchar(30) NOT NULL DEFAULT 'in_progress' COMMENT 'not_started/in_progress/judging/submitted',
                    `total_score` decimal(6,2) DEFAULT NULL COMMENT '总分',
                    `model_trace` longtext COMMENT '组卷模型过程',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`session_id`),
                    KEY `idx_practice_user` (`user_id`, `status`, `create_time`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='练习会话表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `practice_answer` (
                    `answer_id` varchar(32) NOT NULL COMMENT '答题记录ID',
                    `session_id` varchar(32) NOT NULL COMMENT '练习会话ID',
                    `question_item_id` varchar(32) NOT NULL COMMENT '题目ID',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `user_answer` longtext COMMENT '用户答案',
                    `is_correct` tinyint DEFAULT NULL COMMENT '是否正确',
                    `score` decimal(6,2) DEFAULT NULL COMMENT '得分',
                    `judge_comment` longtext COMMENT '判分说明',
                    `model_output` longtext COMMENT '主观题判分模型输出',
                    `judge_source` varchar(30) DEFAULT NULL COMMENT '判分来源：rule/model/mock',
                    `imported_to_mistake` tinyint NOT NULL DEFAULT 0 COMMENT '是否导入错题',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`answer_id`),
                    UNIQUE KEY `uk_practice_answer` (`session_id`, `question_item_id`),
                    KEY `idx_practice_answer_user` (`user_id`, `session_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='练习答题记录表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `question_set_request` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `user_id` varchar(32) NOT NULL COMMENT '用户ID',
                    `idempotency_key` varchar(80) NOT NULL COMMENT '调用方幂等键',
                    `request_hash` varchar(64) DEFAULT NULL COMMENT '请求指纹（sha256）',
                    `set_id` varchar(32) DEFAULT NULL COMMENT '命中的题集ID',
                    `status` varchar(30) NOT NULL DEFAULT 'pending' COMMENT 'pending/succeeded',
                    `response_json` longtext COMMENT '首次成功响应（复用与回放）',
                    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_question_set_request` (`user_id`, `idempotency_key`),
                    KEY `idx_question_set_request_set` (`set_id`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='定向组卷幂等请求表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `course_init_task` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `course_name` varchar(100) NOT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT 'v1' COMMENT '课程版本',
                    `status` varchar(30) NOT NULL COMMENT '状态',
                    `current_step` varchar(100) DEFAULT NULL COMMENT '当前步骤',
                    `error_message` text COMMENT '错误信息',
                    `started_at` datetime DEFAULT NULL COMMENT '开始时间',
                    `finished_at` datetime DEFAULT NULL COMMENT '完成时间',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    `updated_at` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
                    PRIMARY KEY (`id`),
                    UNIQUE KEY `uk_course_init` (`course_name`, `course_version`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程初始化任务表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `personal_document_import` (
                    job_id varchar(32) NOT NULL PRIMARY KEY,
                    user_id varchar(32) NOT NULL,
                    file_name varchar(255) NOT NULL,
                    file_ext varchar(10) NOT NULL,
                    course_name varchar(100) NOT NULL,
                    title varchar(255) NOT NULL,
                    status varchar(30) NOT NULL,
                    message varchar(500) DEFAULT NULL,
                    result_json longtext,
                    imported_set_id varchar(32) DEFAULT NULL,
                    create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    KEY idx_document_owner (user_id, create_time)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """,
                """
                CREATE TABLE IF NOT EXISTS `agent_call_log` (
                    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
                    `request_id` varchar(100) DEFAULT NULL COMMENT '请求ID',
                    `agent_name` varchar(100) NOT NULL COMMENT '智能体名称',
                    `workflow_id` varchar(100) DEFAULT NULL COMMENT '讯飞工作流ID',
                    `course_name` varchar(100) DEFAULT NULL COMMENT '课程名称',
                    `course_version` varchar(50) DEFAULT NULL COMMENT '课程版本',
                    `input_json` longtext COMMENT '输入JSON',
                    `output_json` longtext COMMENT '输出JSON',
                    `status` varchar(30) DEFAULT NULL COMMENT 'success/failed',
                    `error_message` text COMMENT '错误信息',
                    `cost_ms` bigint DEFAULT NULL COMMENT '耗时毫秒',
                    `created_at` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
                    PRIMARY KEY (`id`),
                    KEY `idx_request_id` (`request_id`),
                    KEY `idx_agent_course` (`agent_name`, `course_name`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能体调用日志表'
                """,
                """
                CREATE TABLE IF NOT EXISTS `demo_seed_ledger` (
                    `seed_key` varchar(120) NOT NULL COMMENT '内置目录台账键（catalog / catalog-presence / article:<id> / restore-article:<id> / legacy-signal:<name> / reset-catalog）',
                    `seed_type` varchar(30) NOT NULL DEFAULT 'article' COMMENT 'catalog/article',
                    `data_version` varchar(40) DEFAULT NULL COMMENT '处理时的数据版本',
                    `state` varchar(40) NOT NULL DEFAULT 'applied' COMMENT 'applied/existing/withdrawn_assumed/restored_manual/adopted_legacy/detected/requested/consumed/declared_present',
                    `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                    PRIMARY KEY (`seed_key`),
                    KEY `idx_demo_seed_type` (`seed_type`, `updated_at`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='内置演示目录台账（撤回持久性与旧库迁移审计）'
                """
        );

        try (Statement statement = connection.createStatement()) {
            for (String ddl : ddlList) {
                statement.execute(ddl);
            }
            migrateLegacyStageTasks(statement);
        }
    }

    private void migrateLegacyStageTasks(Statement statement) throws SQLException {
        statement.executeUpdate("""
                INSERT IGNORE INTO stage_task
                    (task_id, user_id, title, course_name, profile_id, path_id, status, create_time, update_time)
                SELECT
                    CONCAT('TASK', LEFT(REPLACE(UUID(), '-', ''), 16)),
                    p.user_id,
                    COALESCE(NULLIF(p.course_name, ''), '待确认课程'),
                    COALESCE(NULLIF(p.course_name, ''), '待确认课程'),
                    p.profile_id,
                    (
                        SELECT lp.path_id
                        FROM learning_path lp
                        WHERE lp.profile_id = p.profile_id AND lp.is_current = 1
                        ORDER BY lp.update_time DESC
                        LIMIT 1
                    ),
                    CASE WHEN p.is_current = 1 THEN 'active' ELSE 'archived' END,
                    p.create_time,
                    p.update_time
                FROM learning_profile p
                """);
    }

    private void addMissingColumns(Connection connection) throws SQLException {
        addColumnIfMissing(connection, "chat_message", "qa_result_json",
                "ALTER TABLE `chat_message` ADD COLUMN `qa_result_json` text DEFAULT NULL COMMENT '原生答疑来源与引用'");
        addColumnIfMissing(connection, "learning_path_milestone", "details_json",
                "ALTER TABLE `learning_path_milestone` ADD COLUMN `details_json` text DEFAULT NULL");
        addColumnIfMissing(connection, "daily_plan", "details_json",
                "ALTER TABLE `daily_plan` ADD COLUMN `details_json` text DEFAULT NULL");
        addColumnIfMissing(connection, "mistake_record", "answer",
                "ALTER TABLE `mistake_record` ADD COLUMN `answer` text COMMENT '参考答案' AFTER `question`");
        // 练习错题导入幂等：只追加来源字段与唯一键，历史错题保持 source_answer_id 为 NULL，不伪造关联。
        addColumnIfMissing(connection, "mistake_record", "source_type",
                "ALTER TABLE `mistake_record` ADD COLUMN `source_type` varchar(30) DEFAULT NULL COMMENT '来源类型：practice_import/manual/agent' AFTER `images`");
        addColumnIfMissing(connection, "mistake_record", "source_answer_id",
                "ALTER TABLE `mistake_record` ADD COLUMN `source_answer_id` varchar(32) DEFAULT NULL COMMENT '来源练习答题记录ID，用于导入幂等' AFTER `source_type`");
        addUniqueIndexIfMissing(connection, "mistake_record", "uk_mistake_user_source_answer",
                "ALTER TABLE `mistake_record` ADD UNIQUE KEY `uk_mistake_user_source_answer` (`user_id`, `source_answer_id`)");
        addColumnIfMissing(connection, "practice_answer", "judge_source",
                "ALTER TABLE `practice_answer` ADD COLUMN `judge_source` varchar(30) DEFAULT NULL COMMENT '判分来源：rule/model/mock' AFTER `model_output`");
        addColumnIfMissing(connection, "daily_plan_feedback", "completed_task_indexes",
                "ALTER TABLE `daily_plan_feedback` ADD COLUMN `completed_task_indexes` text COMMENT '已完成任务下标JSON数组' AFTER `completion_rate`");
		addColumnIfMissing(connection, "mistake_record", "review_count",
				"ALTER TABLE `mistake_record` ADD COLUMN `review_count` int NOT NULL DEFAULT 0 COMMENT '累计复盘次数' AFTER `images`");
        addColumnIfMissing(connection, "learning_path", "course_name",
                "ALTER TABLE `learning_path` ADD COLUMN `course_name` varchar(100) DEFAULT NULL COMMENT '课程名称' AFTER `user_id`");
        addColumnIfMissing(connection, "learning_path", "raw_agent_result",
                "ALTER TABLE `learning_path` ADD COLUMN `raw_agent_result` longtext COMMENT '智能体原始返回' AFTER `is_current`");
        addColumnIfMissing(connection, "learning_path_milestone", "client_key",
                "ALTER TABLE `learning_path_milestone` ADD COLUMN `client_key` varchar(100) DEFAULT NULL COMMENT '智能体临时关联键' AFTER `path_id`");
        addColumnIfMissing(connection, "stage_task", "path_start_date",
                "ALTER TABLE `stage_task` ADD COLUMN `path_start_date` date DEFAULT NULL COMMENT '路径计划开始日期' AFTER `path_id`");
        addColumnIfMissing(connection, "stage_task", "path_end_date",
                "ALTER TABLE `stage_task` ADD COLUMN `path_end_date` date DEFAULT NULL COMMENT '路径计划结束日期' AFTER `path_start_date`");
        addColumnIfMissing(connection, "stage_task", "planned_days",
                "ALTER TABLE `stage_task` ADD COLUMN `planned_days` int DEFAULT NULL COMMENT '路径计划天数' AFTER `path_end_date`");
        addColumnIfMissing(connection, "daily_plan", "expected_outcome",
                "ALTER TABLE `daily_plan` ADD COLUMN `expected_outcome` varchar(500) DEFAULT NULL COMMENT '当日预期学习成果' AFTER `estimated_minutes`");
        addColumnIfMissing(connection, "daily_plan", "resource_suggestions",
                "ALTER TABLE `daily_plan` ADD COLUMN `resource_suggestions` text COMMENT '资源生成建议，JSON数组字符串' AFTER `expected_outcome`");
        addColumnIfMissing(connection, "resource_material", "set_id",
                "ALTER TABLE `resource_material` ADD COLUMN `set_id` varchar(32) DEFAULT NULL COMMENT '所属题集ID' AFTER `material_id`");
        addColumnIfMissing(connection, "resource_material", "file_role",
                "ALTER TABLE `resource_material` ADD COLUMN `file_role` varchar(30) DEFAULT 'mixed' COMMENT 'question/answer/mixed/other' AFTER `file_url`");
        addColumnIfMissing(connection, "resource_material", "display_order",
                "ALTER TABLE `resource_material` ADD COLUMN `display_order` int NOT NULL DEFAULT 0 COMMENT '题集内文件顺序' AFTER `file_role`");
        addColumnIfMissing(connection, "resource_material", "file_hash",
                "ALTER TABLE `resource_material` ADD COLUMN `file_hash` varchar(64) DEFAULT NULL COMMENT '文件SHA-256' AFTER `file_path`");
        addColumnIfMissing(connection, "question_set", "set_no",
                "ALTER TABLE `question_set` ADD COLUMN `set_no` varchar(32) DEFAULT NULL COMMENT '题集序号' AFTER `set_id`");
        addColumnIfMissing(connection, "question_set", "category_primary",
                "ALTER TABLE `question_set` ADD COLUMN `category_primary` varchar(50) DEFAULT NULL COMMENT '统一分类：考研真题/名校期末/专项练习/综合练习' AFTER `set_type`");
        addColumnIfMissing(connection, "question_set", "category_secondary",
                "ALTER TABLE `question_set` ADD COLUMN `category_secondary` varchar(50) DEFAULT NULL COMMENT '旧版分类兼容字段' AFTER `category_primary`");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE question_set
                    SET category_primary = CASE
                            WHEN category_primary IN ('考研真题', '名校期末', '专项练习', '综合练习') THEN category_primary
                            WHEN category_primary LIKE '%考研%' OR category_secondary LIKE '%考研%' THEN '考研真题'
                            WHEN category_primary LIKE '%名校%' OR category_primary LIKE '%期末%'
                                 OR category_secondary LIKE '%名校%' OR category_secondary LIKE '%期末%' THEN '名校期末'
                            WHEN category_primary LIKE '%专题%' OR category_secondary LIKE '%专题%'
                                 OR set_type = 'special' THEN '专项练习'
                            WHEN category_secondary IN ('考研真题', '名校期末', '专项练习', '综合练习') THEN category_secondary
                            ELSE '综合练习'
                        END,
                        category_secondary = ''
                    WHERE scope = 'public'
                    """);
            statement.executeUpdate("""
                    UPDATE question_set
                    SET set_type = CASE category_primary
                            WHEN '考研真题' THEN 'postgraduate'
                            WHEN '名校期末' THEN 'final'
                            WHEN '专项练习' THEN 'special'
                            ELSE 'comprehensive'
                        END
                    WHERE scope = 'public'
                    """);
        }
        addColumnIfMissing(connection, "question_set", "parse_status",
                "ALTER TABLE `question_set` ADD COLUMN `parse_status` varchar(30) NOT NULL DEFAULT 'pending' COMMENT 'uploaded/parsing/parsed/failed' AFTER `model_trace`");
        addColumnIfMissing(connection, "question_set", "parse_message",
                "ALTER TABLE `question_set` ADD COLUMN `parse_message` text COMMENT '题集解析状态说明' AFTER `parse_status`");
        addColumnIfMissing(connection, "question_set", "parse_completed_time",
                "ALTER TABLE `question_set` ADD COLUMN `parse_completed_time` datetime DEFAULT NULL COMMENT 'parse completion time' AFTER `parse_message`");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE question_set
                    SET parse_completed_time = update_time
                    WHERE parse_status = 'parsed' AND parse_completed_time IS NULL
                    """);
        }
        addColumnIfMissing(connection, "question_item", "content_hash",
                "ALTER TABLE `question_item` ADD COLUMN `content_hash` varchar(64) DEFAULT NULL COMMENT '规范化题目内容SHA-256' AFTER `question_item_id`");
        addColumnIfMissing(connection, "question_item", "display_order",
                "ALTER TABLE `question_item` ADD COLUMN `display_order` int NOT NULL DEFAULT 0 COMMENT '题集内题目顺序' AFTER `content_hash`");
        addColumnIfMissing(connection, "question_item", "question_no",
                "ALTER TABLE `question_item` ADD COLUMN `question_no` varchar(80) DEFAULT NULL COMMENT '原试卷题号' AFTER `display_order`");
        addColumnIfMissing(connection, "question_item", "section_key",
                "ALTER TABLE `question_item` ADD COLUMN `section_key` varchar(80) DEFAULT NULL COMMENT '标准化大题标识' AFTER `question_no`");
        addColumnIfMissing(connection, "question_bank", "content_hash",
                "ALTER TABLE `question_bank` ADD COLUMN `content_hash` varchar(64) DEFAULT NULL COMMENT '规范化题目内容SHA-256' AFTER `question_id`");
        addColumnIfMissing(connection, "article", "image_object_key",
                "ALTER TABLE `article` ADD COLUMN `image_object_key` varchar(255) DEFAULT NULL COMMENT '对象存储Key' AFTER `image_url`");
        addColumnIfMissing(connection, "article", "image_file_name",
                "ALTER TABLE `article` ADD COLUMN `image_file_name` varchar(255) DEFAULT NULL COMMENT '原始图片文件名' AFTER `image_object_key`");
        addColumnIfMissing(connection, "article", "image_path",
                "ALTER TABLE `article` ADD COLUMN `image_path` varchar(500) DEFAULT NULL COMMENT '本地兜底图片路径' AFTER `image_file_name`");
        addColumnIfMissing(connection, "article", "image_content_type",
                "ALTER TABLE `article` ADD COLUMN `image_content_type` varchar(100) DEFAULT NULL COMMENT '图片Content-Type' AFTER `image_path`");
    }

    private void addColumnIfMissing(Connection connection, String tableName, String columnName, String alterSql)
            throws SQLException {
        if (columnExists(connection, tableName, columnName)) {
            return;
        }

        try (Statement statement = connection.createStatement()) {
            statement.execute(alterSql);
            log.info("Added missing column {}.{}", tableName, columnName);
        }
    }

    private boolean columnExists(Connection connection, String tableName, String columnName) throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        try (ResultSet columns = metaData.getColumns(connection.getCatalog(), null, tableName, columnName)) {
            return columns.next();
        }
    }

    private void addUniqueIndexIfMissing(Connection connection, String tableName, String indexName, String alterSql)
            throws SQLException {
        if (indexExists(connection, tableName, indexName)) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            statement.execute(alterSql);
            log.info("Added missing unique index {}.{}", tableName, indexName);
        }
    }

    private boolean indexExists(Connection connection, String tableName, String indexName) throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        try (ResultSet indexes = metaData.getIndexInfo(connection.getCatalog(), null, tableName, false, false)) {
            while (indexes.next()) {
                String current = indexes.getString("INDEX_NAME");
                if (current != null && current.equalsIgnoreCase(indexName)) {
                    return true;
                }
            }
        }
        return false;
    }
}
