package com.a3.multi_agent_backend.model.dto;

import lombok.Data;

/**
 * 查询聊天历史请求参数。
 */
@Data
public class ChatHistoryQueryDTO {

    /**
     * 要查询的会话 ID。
     * 必填，后端会校验该会话是否属于当前登录用户。
     */
    private String sessionId;

    /**
     * 上滑加载更早消息时传入的游标消息 ID。
     * 为空：查询该会话最近 limit 条消息。
     * 不为空：先找到该消息的 createTime，再查询它之前的更早消息。
     */
    private String beforeId;

    /**
     * 每次加载的消息数量。
     * 为空时默认 20，后端会限制最大值，避免一次加载过多。
     */
    private Integer limit;
}
