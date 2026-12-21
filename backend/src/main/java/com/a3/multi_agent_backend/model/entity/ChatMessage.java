package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 聊天消息表实体，对应 chat_message。
 * 一条记录表示用户或 AI 在某个会话中的一条发言。
 */
@Data
@TableName("chat_message")
public class ChatMessage {

    /** 消息主键，32 位 UUID。 */
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;

    /** 所属会话 ID，对应 chat_session.id。 */
    @TableField("session_id")
    private String sessionId;

    /** 消息所属用户 ID，对应 user.id，用于保证用户只能读取自己的聊天记录。 */
    @TableField("user_id")
    private String userId;

    /** 消息角色：user 表示用户消息，assistant 表示 AI 回复。 */
    private String role;

    /** 消息正文内容。 */
    private String content;

    /** 预留的智能体事件 ID，用于未来接入多轮工作流、断点续答等能力。 */
    @TableField("event_id")
    private String eventId;

    @TableField("qa_result_json")
    private String qaResultJson;

    /** 消息创建时间。 */
    @TableField(value = "create_time", fill = FieldFill.INSERT)
    private LocalDateTime createTime;
}
