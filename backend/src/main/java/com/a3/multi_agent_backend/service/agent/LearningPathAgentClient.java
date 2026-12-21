package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.model.vo.PathAgentCallResultVO;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO;
import com.a3.multi_agent_backend.service.AgentCallLogService;
import com.a3.multi_agent_backend.service.AgentCallLogService.Outcome;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
public class LearningPathAgentClient {

    private static final String AGENT_NAME = "学习路径规划智能体";
    @Value("${agent.path-generate-url:${agent.profile-build-url}}")
    private String pathGenerateUrl;

    @Value("${agent.api-key}")
    private String apiKey;

    @Value("${agent.api-secret}")
    private String apiSecret;

    @Value("${agent.path-flow-id:}")
    private String pathFlowId;

    private static final int MAX_EMPTY_OUTPUT_ATTEMPTS = 2;

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final AgentCallLogService agentCallLogService;
    private final AgentEngineSelection engine;

    @Autowired
    public LearningPathAgentClient(AgentCallLogService agentCallLogService, AgentEngineSelection engine) {
        this(agentCallLogService, createRestTemplate(), engine);
    }

    LearningPathAgentClient(AgentCallLogService agentCallLogService, RestTemplate restTemplate, AgentEngineSelection engine) {
        this.agentCallLogService = agentCallLogService;
        this.restTemplate = restTemplate;
        this.engine = engine;
    }

    public PathAgentCallResultVO generatePath(String requestId, Map<String, Object> requestJson) {
        engine.requireLegacy();
        if (!StringUtils.hasText(pathFlowId)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "学习路径智能体 flowId 未配置");
        }

        Map<String, Object> parameters = Map.of("AGENT_USER_INPUT", buildAgentUserInput(requestJson));
        String inputJson = toJson(parameters);
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("flow_id", pathFlowId);
        requestBody.put("parameters", parameters);
        requestBody.put("stream", false);

        for (int attempt = 1; attempt <= MAX_EMPTY_OUTPUT_ATTEMPTS; attempt++) {
            long start = System.currentTimeMillis();
            String rawResponse = null;
            requestBody.put("uid", newAgentUid());
            try {
                rawResponse = post(pathGenerateUrl, requestBody);
                String outputJson = parseOutputJson(rawResponse);
                PathAgentResultVO result = objectMapper.readValue(outputJson, PathAgentResultVO.class);
                saveLog(requestId, inputJson, outputJson, Outcome.SUCCEEDED, start);

                PathAgentCallResultVO callResult = new PathAgentCallResultVO();
                callResult.setRequestId(requestId);
                callResult.setRawResponse(rawResponse);
                callResult.setOutputJson(outputJson);
                callResult.setResult(result);
                return callResult;
            } catch (EmptyPathAgentOutputException e) {
                saveLog(requestId, inputJson, rawResponse, Outcome.EMPTY_OUTPUT, start);
                log.warn("学习路径智能体返回空输出，requestId={}, attempt={}", requestId, attempt);
                if (attempt == MAX_EMPTY_OUTPUT_ATTEMPTS) {
                    throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR,
                            "学习路径智能体连续两次最终输出为空，请检查工作流结束节点的输出变量");
                }
            } catch (RestClientResponseException e) {
                saveLog(requestId, inputJson, null, Outcome.HTTP_FAILURE, start);
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR,
                        "学习路径智能体请求失败（HTTP " + e.getStatusCode().value() + "）");
            } catch (ResourceAccessException e) {
                saveLog(requestId, inputJson, null, Outcome.CONNECTION_FAILURE, start);
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "学习路径智能体连接失败，请稍后重试");
            } catch (BusinessException e) {
                saveLog(requestId, inputJson, rawResponse, Outcome.INVALID_RESPONSE, start);
                throw e;
            } catch (Exception e) {
                log.warn("解析学习路径智能体结果失败，requestId={}, errorType={}", requestId, e.getClass().getSimpleName());
                saveLog(requestId, inputJson, rawResponse, Outcome.INVALID_RESPONSE, start);
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "学习路径智能体输出格式无效");
            }
        }
        throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "学习路径智能体调用失败");
    }

    private String post(String url, Map<String, Object> requestBody) {
        var requestEntity = new HttpEntity<>(requestBody, buildHeaders());
        ResponseEntity<String> response = restTemplate.postForEntity(url, requestEntity, String.class);
        String body = response.getBody();
        if (!response.getStatusCode().is2xxSuccessful() || !StringUtils.hasText(body)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "学习路径智能体返回异常");
        }
        return body;
    }

    private String buildAgentUserInput(Map<String, Object> requestJson) {
        return toJson(requestJson);
    }

    private HttpHeaders buildHeaders() {
        if (!StringUtils.hasText(apiKey) || !StringUtils.hasText(apiSecret)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "智能体鉴权配置不完整");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "Bearer " + apiKey + ":" + apiSecret);
        return headers;
    }

    private String parseOutputJson(String rawResponse) {
        try {
            JsonNode root = objectMapper.readTree(rawResponse);

            if (root.has("code") && !isSuccessCode(root.path("code"))) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "学习路径智能体拒绝请求");
            }

            String content = root.path("choices").path(0).path("delta").path("content").asText();
            if (!StringUtils.hasText(content)) {
                content = root.path("choices").path(0).path("message").path("content").asText();
            }
            if (!StringUtils.hasText(content)) {
                content = root.path("output").asText();
            }
            if (!StringUtils.hasText(content) && (root.has("choices") || root.has("code"))) {
                throw new EmptyPathAgentOutputException(
                        "学习路径智能体最终输出为空，请检查工作流代码节点是否返回 output 为空，以及结束节点是否只输出了 {{output}}"
                );
            }
            if (!StringUtils.hasText(content)) {
                content = rawResponse;
            }

            String jsonContent = extractJsonContent(content);
            JsonNode parsed = objectMapper.readTree(jsonContent);
            if (parsed.has("output") && parsed.path("output").isTextual() && parsed.size() == 1) {
                jsonContent = extractJsonContent(parsed.path("output").asText());
            }
            jsonContent = unwrapPathResultJson(jsonContent);
            return jsonContent;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "学习路径智能体输出不是合法 JSON"
            );
        }
    }

    private String unwrapPathResultJson(String jsonContent) throws Exception {
        JsonNode parsed = objectMapper.readTree(jsonContent);
        if (looksLikePathResult(parsed)) {
            return toJson(parsed);
        }

        JsonNode dataNode = parsed.get("data");
        if (dataNode != null && !dataNode.isNull()) {
            return unwrapPathPayloadNode(parsed, dataNode, "data");
        }

        JsonNode resultNode = parsed.get("result");
        if (resultNode != null && !resultNode.isNull()) {
            return unwrapPathPayloadNode(parsed, resultNode, "result");
        }

        JsonNode outputNode = parsed.get("output");
        if (outputNode != null && !outputNode.isNull()) {
            return unwrapPathPayloadNode(parsed, outputNode, "output");
        }

        if (parsed.has("code") && !isSuccessCode(parsed.path("code"))) {
            String message = parsed.path("message").asText("学习路径智能体返回错误");
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), message);
        }
        return jsonContent;
    }

    private String unwrapPathPayloadNode(JsonNode wrapperNode, JsonNode payloadNode, String fieldName) throws Exception {
        if (payloadNode.isTextual()) {
            return unwrapPathResultJson(extractJsonContent(payloadNode.asText()));
        }
        if (payloadNode.isObject()) {
            return unwrapPathResultJson(toJson(payloadNode));
        }
        if (wrapperNode.has("code") && !isSuccessCode(wrapperNode.path("code"))) {
            String message = wrapperNode.path("message").asText("学习路径智能体返回错误");
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), message);
        }
        throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径智能体返回 " + fieldName + " 结构不合法");
    }

    private boolean looksLikePathResult(JsonNode node) {
        return node != null
                && node.isObject()
                && (node.has("phaseGoal")
                || node.has("phase_goal")
                || node.has("learningPath")
                || node.has("learning_path"));
    }

    private boolean isSuccessCode(JsonNode codeNode) {
        if (codeNode == null || codeNode.isMissingNode() || codeNode.isNull()) {
            return true;
        }
        if (codeNode.isInt() || codeNode.isLong()) {
            int code = codeNode.asInt();
            return code == 0 || code == 200;
        }
        String code = codeNode.asText("");
        return "0".equals(code) || "200".equals(code) || "success".equalsIgnoreCase(code);
    }

    private String extractJsonContent(String content) {
        if (!StringUtils.hasText(content)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径智能体返回内容为空");
        }

        String text = content.trim();
        if (text.startsWith("```json")) {
            text = text.replaceFirst("```json", "").trim();
        }
        if (text.startsWith("```")) {
            text = text.replaceFirst("```", "").trim();
        }
        if (text.endsWith("```")) {
            text = text.substring(0, text.length() - 3).trim();
        }

        int start = text.indexOf("{");
        int end = text.lastIndexOf("}");
        if (start == -1 || end == -1 || start > end) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习路径智能体返回内容不是合法 JSON");
        }
        return text.substring(start, end + 1);
    }

    private void saveLog(String requestId, String input, String output, Outcome outcome, long startedAt) {
        try {
            agentCallLogService.record(requestId, AGENT_NAME, input, output, outcome, System.currentTimeMillis() - startedAt);
        } catch (Exception e) {
            log.warn("保存智能体调用日志失败，requestId={}, errorType={}", requestId, e.getClass().getSimpleName());
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return String.valueOf(value);
        }
    }

    private static RestTemplate createRestTemplate() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(30));
        requestFactory.setReadTimeout(Duration.ofMinutes(8));
        return new RestTemplate(requestFactory);
    }

    private String newAgentUid() {
        return "path-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private static class EmptyPathAgentOutputException extends BusinessException {
        private EmptyPathAgentOutputException(String message) {
            super(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), message);
        }
    }
}
