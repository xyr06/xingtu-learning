package com.a3.multi_agent_backend.agent.credential;

/**
 * 传给 Agent 适配层的凭据上下文。source 决定优先级：ACCOUNT 覆盖 SERVER_DEFAULT，NONE 表示未配置。
 * toString 恒为掩码，避免上下文被日志、异常或诊断打印时带出明文 Key。
 */
public record AgentCredentialContext(String source, String provider, String model, String baseUrl, String apiKey,
                                     String problem) {
    public static final String ACCOUNT = "ACCOUNT";
    public static final String SERVER_DEFAULT = "SERVER_DEFAULT";
    public static final String NONE = "NONE";

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank() && baseUrl != null && !baseUrl.isBlank()
                && model != null && !model.isBlank();
    }

    public String maskedApiKey() {
        return CredentialCipher.mask(apiKey);
    }

    @Override
    public String toString() {
        return "AgentCredentialContext[source=" + source + ", provider=" + provider + ", model=" + model
                + ", baseUrl=" + baseUrl + ", apiKey=" + maskedApiKey() + ", problem=" + problem + "]";
    }
}
