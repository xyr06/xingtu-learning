package com.a3.multi_agent_backend.model.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 返回给前端展示的一条历史会话。
 */
@Data
public class ChatSessionVO {

    /** 会话 ID。 */
    private String id;

    /** 会话标题。 */
    private String title;

    /** 会话创建时间。 */
    private LocalDateTime createTime;

    /** 会话最后更新时间。 */
    private LocalDateTime updateTime;
}
