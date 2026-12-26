package com.a3.multi_agent_backend.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.LocalDate;

/**
 * 发送聊天消息请求体。
 */
@Data
public class ChatSendDTO {
    /** Typed answers from date/time controls; never parsed from the display label. */
    @jakarta.validation.Valid
    private com.a3.multi_agent_backend.agent.run.AgentRun.Planning planningInput;

    /** Explicitly selected, owner-authorized learning materials; null keeps the prior selection. */
    @jakarta.validation.constraints.Size(max = com.a3.multi_agent_backend.agent.run.AgentRun.MAX_PROFILE_MATERIALS)
    private java.util.List<@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 40) String> profileMaterialIds;

    /**
     * 当前会话 ID。
     * 可为空：为空表示这是新对话的第一条消息，后端会自动创建 chat_session。
     * 不为空：后端会校验该会话是否属于当前登录用户。
     */
    private String sessionId;

    /**
     * 智能体追问事件 ID。
     * 可为空：表示这是新一轮画像构建输入，后端调用 buildProfile。
     * 不为空：表示用户正在回答智能体上一轮追问，后端调用 resumeBuildProfile。
     */
    private String eventId;

    /**
     * 用户输入的消息内容。
     * 不能为空，后端会保存为 role=user 的 chat_message。
     */
    @NotBlank(message = "消息内容不能为空")
    private String content;

    /**
     * 当前聊天模式。
     * auto：自动判断用户意图
     * profile_build：构建学习画像
     * profile_update：更新学习画像
     * path_build：规划学习路径
     * qa：学习问答
     */
    private String mode;

    /** Public course catalog entry selected for independently verified course Q&A. */
    private Long courseKnowledgeId;

    /**
     * Whether the request explicitly starts a new operation from the action panel.
     */
    private Boolean startOperation;

    /**
     * Whether this operation was recommended automatically after a profile update.
     * When true, the backend directly generates an adjustment draft instead of
     * asking the user to describe the change again.
     */
    private Boolean autoAdjust;

    /**
     * 触发本次自动联动的画像版本 ID。
     * 仅在用户刚确认画像更新并选择同步调整路径或每日计划时传入，
     * 用于在产物成功导入后把选择精确记录到对应画像版本。
     */
    private String sourceProfileVersionId;

    /**
     * 更新画像、生成路径或更新路径时选择的阶段任务 ID。
     */
    private String targetTaskId;

    /**
     * Learning path schedule selected by the user.
     */
    private LocalDate pathStartDate;

    private LocalDate pathEndDate;

    /**
     * 继续修改某条尚未导入的聊天画像草稿时传入。
     */
    private String sourceArtifactId;
}
