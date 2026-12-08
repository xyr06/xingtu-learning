package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("chat_artifact")
public class ChatArtifact {

    @TableId(value = "artifact_id", type = IdType.INPUT)
    private String artifactId;

    @TableField("user_id")
    private String userId;

    @TableField("session_id")
    private String sessionId;

    @TableField("message_id")
    private String messageId;

    @TableField("artifact_type")
    private String artifactType;

    @TableField("operation_type")
    private String operationType;

    @TableField("target_task_id")
    private String targetTaskId;

    @TableField("payload_json")
    private String payloadJson;

    private String status;

    @TableField("imported_entity_id")
    private String importedEntityId;

    @TableField("create_time")
    private LocalDateTime createTime;

    @TableField("update_time")
    private LocalDateTime updateTime;
}
