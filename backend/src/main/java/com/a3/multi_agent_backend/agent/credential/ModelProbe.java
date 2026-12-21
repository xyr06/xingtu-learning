package com.a3.multi_agent_backend.agent.credential;

/**
 * 受控供应商端点探测，核对目录并用受限生成请求验证所选型号。
 * 结果只保留固定类别和时延。
 */
public interface ModelProbe {

    ProbeResult probe(String baseUrl, String apiKey, String model);

    /** code 取值：VERIFIED、UNAUTHORIZED、RATE_LIMITED、TIMEOUT、UNREACHABLE、PROVIDER_ERROR、INVALID_RESPONSE。 */
    record ProbeResult(String code, long latencyMs) {
        public static final String VERIFIED = "VERIFIED";
        public static final String UNAUTHORIZED = "UNAUTHORIZED";
        public static final String MODEL_UNAVAILABLE = "MODEL_UNAVAILABLE";
        public static final String RATE_LIMITED = "RATE_LIMITED";
        public static final String TIMEOUT = "TIMEOUT";
        public static final String UNREACHABLE = "UNREACHABLE";
        public static final String PROVIDER_ERROR = "PROVIDER_ERROR";
        public static final String INVALID_RESPONSE = "INVALID_RESPONSE";

        public boolean ok() {
            return VERIFIED.equals(code);
        }
    }
}
