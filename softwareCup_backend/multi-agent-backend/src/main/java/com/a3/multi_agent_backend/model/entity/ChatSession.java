package com.a3.multi_agent_backend.model.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 聊天会话表实体，对应 chat_session。
 * 一条记录表示用户和 AI 的一组连续对话，下面包含多条 chat_message。
 */
@Data
@TableName("chat_session")
public class ChatSession {

    /** 会话主键，32 位 UUID。 */
    @TableId(type = IdType.ASSIGN_UUID)
    private String id;

    /** 会话所属用户 ID，对应 user.id。 */
    @TableField("user_id")
    private String userId;

    /** 会话标题，默认取首条用户消息的前若干字。 */
    private String title;

    /** 会话创建时间。 */
    @TableField(value = "create_time", fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    /** 会话最后更新时间，用于历史会话列表排序。 */
    @TableField(value = "update_time", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
