package com.a3.multi_agent_backend.agent.credential;

/** 凭据不可用：主密钥缺失/非法、密文损坏或账号未配置。错误码固定，便于前端区分。 */
public class CredentialUnavailableException extends RuntimeException {
    private final String code;

    public CredentialUnavailableException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
