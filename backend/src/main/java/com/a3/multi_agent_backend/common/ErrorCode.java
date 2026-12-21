package com.a3.multi_agent_backend.common;

import lombok.Getter;

@Getter
public enum ErrorCode {
    SUCCESS(200, "操作成功"),
    PARAMS_ERROR(400, "请求参数错误"),
    NOT_LOGIN_ERROR(401, "未登录"),
    NO_AUTH_ERROR(403, "无权限"),
    NOT_FOUND_ERROR(404, "请求数据不存在"),
    FORBIDDEN_ERROR(403, "禁止访问"),
    SYSTEM_ERROR(500, "系统内部异常"),
    OPERATION_ERROR(50010, "操作失败"),

    // 智能体相关自定义错误
    AGENT_RESPONSE_ERROR(50020, "智能体响应异常"),
    AGENT_ENGINE_DISABLED(40910, "当前部署未启用此智能体引擎"),
    AGENT_SERVER_MODEL_REQUIRED(40911, "星图模型服务尚未启用，请联系管理员。资料和历史仍可查看。"),
    AGENT_ACCOUNT_MODEL_RETIRED(41010, "账号模型配置已停用。星图模型由部署管理员统一设置。"),
    KNOWLEDGE_BASE_MISSING(50030, "知识库未关联"),
    AUTO_GENERATION_MATERIAL_MISSING(40010, "近期没有可用于自动组卷的学习素材"),

    // 定向个性化组卷（D4 契约 v1，供画像/路径侧调用）
    PERSONAL_SET_CANDIDATES_INSUFFICIENT(40011, "可组卷题目不足"),
    PERSONAL_SET_MODEL_UNAVAILABLE(40012, "当前部署未配置可用模型，无法生成新题"),
    PERSONAL_SET_KNOWLEDGE_UNVERIFIED(40013, "知识点无法验证属于该课程"),
    PERSONAL_SET_NO_MATCH(40014, "题库中没有匹配该知识点的题目"),
    PERSONAL_SET_REQUEST_CONFLICT(40922, "幂等键已用于不同的请求参数"),
    PERSONAL_SET_MODEL_INVALID_OUTPUT(50021, "模型输出无法生成可作答题目"),

    // 星图资料库与账号级模型配置
    MATERIAL_UNSUPPORTED(40031, "不支持该资料类型"),
    MATERIAL_LIMIT(40032, "资料数量、大小或页数超出限制"),
    MATERIAL_CONFLICT(40921, "资料状态冲突，请刷新后重试"),
    CREDENTIAL_UNAVAILABLE(50310, "凭据服务不可用");

    private final int code;
    private final String message;

    ErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
