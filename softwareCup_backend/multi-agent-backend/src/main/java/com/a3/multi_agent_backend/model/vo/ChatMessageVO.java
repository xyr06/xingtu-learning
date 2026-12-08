package com.a3.multi_agent_backend.model.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 返回给前端展示的一条聊天消息。
 */
@Data
public class ChatMessageVO {

    /** 消息 ID。 */
    private String id;

    /** 所属会话 ID。 */
    private String sessionId;

    /** 消息角色：user 或 assistant。 */
    private String role;

    /** 消息正文。 */
    private String content;

    /** 预留事件 ID，当前可为空。 */
    private String eventId;

    /** 消息创建时间。 */
    private LocalDateTime createTime;

    /** 该消息关联的可导入画像或路径草稿。 */
    private Map<String, Object> artifact;

    private String answerSource;
    private String answerStatus;
    private String answerErrorCode;
    private String materialStatus;
    private String credentialProblem;
    private List<Map<String, Object>> citations;
    private Map<String, Object> trust;
}
