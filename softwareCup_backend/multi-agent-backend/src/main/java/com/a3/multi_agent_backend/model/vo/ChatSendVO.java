package com.a3.multi_agent_backend.model.vo;

import lombok.Data;

import java.util.Map;

/**
 * 发送消息后的返回结果。
 */
@Data
public class ChatSendVO {

    /** 当前会话 ID；新会话时由后端生成并返回。 */
    private String sessionId;

    /** 当前会话标题。 */
    private String sessionTitle;

    /** 本次实际执行的聊天模式。 */
    private String mode;

    /** 返回数据类型，便于前端后续扩展不同智能体结果。 */
    private String resultType;

    /** 是否需要用户继续回答智能体追问。 */
    private Boolean needReply;

    /** 智能体追问事件 ID，需要继续回答时返回。 */
    private String eventId;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    private Map<String, String> pendingContext;

    /** 画像构建完成后返回的画像数据；需要继续回答时为空。 */
    private Object profile;

    /** 画像或路径预览草稿。 */
    private Object artifact;

    /** 已保存的用户消息。 */
    private ChatMessageVO userMessage;

    /** 已保存的 AI 回复消息。 */
    private ChatMessageVO assistantMessage;

    /** 输入和输出两侧的内容安全检查报告。 */
    private Map<String, Object> safety;

    /** 学习问答的引用、置信度和事实一致性质检报告。 */
    private Map<String, Object> trust;
}
