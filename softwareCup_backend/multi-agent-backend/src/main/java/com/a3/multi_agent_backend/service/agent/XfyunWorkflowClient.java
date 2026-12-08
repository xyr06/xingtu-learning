package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.agent.AgentEngineSelection;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.service.AgentCallLogService;
import com.a3.multi_agent_backend.service.AgentCallLogService.Outcome;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
public class XfyunWorkflowClient {

    @Value("${agent.api-key}")
    private String apiKey;

    @Value("${agent.api-secret}")
    private String apiSecret;

    private final RestTemplate restTemplate = new RestTemplate();
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final AgentCallLogService callLogs;
    private final AgentEngineSelection engine;
    private final Map<String, Set<String>> ignoredParametersByWorkflow = new ConcurrentHashMap<>();

    public XfyunWorkflowClient(AgentCallLogService callLogs, AgentEngineSelection engine) {
        this.callLogs = callLogs;
        this.engine = engine;
    }

    public WorkflowInvokeResult invoke(WorkflowInvokeRequest request) {
        engine.requireLegacy();
        if (!StringUtils.hasText(request.getUrl())) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), request.getAgentName() + " URL is not configured");
        }
        if (!StringUtils.hasText(request.getWorkflowId())) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), request.getAgentName() + " workflowId is not configured");
        }

        long start = System.currentTimeMillis();
        Map<String, Object> parameters = request.getParameters() == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(request.getParameters());
        removeIgnoredParameters(request.getWorkflowId(), parameters);
        int maxAttempts = Math.max(parameters.size(), 1);
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            String inputJson = toJson(parameters);
            Map<String, Object> requestBody = buildRequestBody(request, parameters);

            try {
                String rawResponse = post(request.getUrl(), requestBody, parameters);
                String outputJson = parseOutputJson(rawResponse, request.getAgentName(), parameters);
                saveLog(request, inputJson, outputJson, Outcome.SUCCEEDED, System.currentTimeMillis() - start);

                WorkflowInvokeResult result = new WorkflowInvokeResult();
                result.setRawResponse(rawResponse);
                result.setOutputJson(outputJson);
                return result;
            } catch (BusinessException e) {
                String unknownParameter = e instanceof WorkflowFailure failure ? failure.parameter : null;
                if (unknownParameter != null && parameters.size() > 1 && attempt + 1 < maxAttempts) {
                    parameters.remove(unknownParameter);
                    rememberIgnoredParameter(request.getWorkflowId(), unknownParameter);
                    log.warn("Workflow parameter compatibility retry, requestId={}, attempt={}", request.getRequestId(), attempt + 1);
                    continue;
                }
                Outcome outcome = e instanceof WorkflowFailure failure ? failure.outcome : Outcome.INVALID_RESPONSE;
                saveLog(request, inputJson, null, outcome, System.currentTimeMillis() - start);
                throw e;
            } catch (Exception e) {
                log.warn("Workflow invocation failed, requestId={}, errorType={}", request.getRequestId(), e.getClass().getSimpleName());
                saveLog(request, inputJson, null, Outcome.INVALID_RESPONSE, System.currentTimeMillis() - start);
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "旧版工作流返回异常");
            }
        }
        throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR, "旧版工作流参数兼容重试失败");
    }

    private Map<String, Object> buildRequestBody(WorkflowInvokeRequest request, Map<String, Object> parameters) {
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("flow_id", request.getWorkflowId());
        requestBody.put("uid", resolveUidPrefix(request) + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16));
        requestBody.put("parameters", parameters);
        requestBody.put("stream", false);
        return requestBody;
    }

    private String resolveUidPrefix(WorkflowInvokeRequest request) {
        return StringUtils.hasText(request.getUidPrefix()) ? request.getUidPrefix() : "agent";
    }

    private void removeIgnoredParameters(String workflowId, Map<String, Object> parameters) {
        Set<String> ignoredParameters = ignoredParametersByWorkflow.get(workflowId);
        if (ignoredParameters == null || ignoredParameters.isEmpty()) {
            return;
        }
        parameters.keySet().removeIf(ignoredParameters::contains);
    }

    private void rememberIgnoredParameter(String workflowId, String parameterName) {
        ignoredParametersByWorkflow
                .computeIfAbsent(workflowId, ignored -> ConcurrentHashMap.newKeySet())
                .add(parameterName);
    }

    private String findUnknownInputParameter(String message, Map<String, Object> parameters) {
        if (!StringUtils.hasText(message) || parameters == null || parameters.isEmpty()) {
            return null;
        }

        for (String key : parameters.keySet()) {
            if (message.contains("-" + key + " does not exist")
                    || message.contains(key + " does not exist")) {
                return key;
            }
        }
        return null;
    }

    private String post(String url, Map<String, Object> requestBody, Map<String, Object> parameters) {
        HttpHeaders headers = buildHeaders();
        HttpEntity<Map<String, Object>> requestEntity = new HttpEntity<>(requestBody, headers);

        try {
            ResponseEntity<String> response = restTemplate.postForEntity(url, requestEntity, String.class);
            String responseBody = response.getBody();
            if (!response.getStatusCode().is2xxSuccessful() || !StringUtils.hasText(responseBody)) {
                throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "agent returned an empty or non-2xx response");
            }
            return responseBody;
        } catch (RestClientResponseException e) {
            throw providerRejection(Outcome.HTTP_FAILURE, e.getStatusCode().value(),
                    e.getResponseBodyAsString(), parameters);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new WorkflowFailure(Outcome.CONNECTION_FAILURE, "旧版工作流连接失败，请稍后重试", null);
        }
    }

    private HttpHeaders buildHeaders() {
        if (!StringUtils.hasText(apiKey) || !StringUtils.hasText(apiSecret)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "agent authorization is incomplete");
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", "Bearer " + apiKey + ":" + apiSecret);
        return headers;
    }

    private String parseOutputJson(String rawResponse, String agentName, Map<String, Object> parameters) {
        try {
            JsonNode root = objectMapper.readTree(rawResponse);
            int code = root.path("code").asInt(0);
            if (root.has("code") && code != 0) {
                throw providerRejection(Outcome.WORKFLOW_REJECTED, code, root.path("message").asText(), parameters);
            }

            String content = root.path("choices").path(0).path("delta").path("content").asText();
            if (!StringUtils.hasText(content)) {
                content = root.path("choices").path(0).path("message").path("content").asText();
            }
            if (!StringUtils.hasText(content)) {
                content = root.path("output").asText();
            }
            if (!StringUtils.hasText(content)) {
                content = rawResponse;
            }

            String jsonContent = extractJsonContent(content, agentName);
            JsonNode parsed = objectMapper.readTree(jsonContent);
            if (parsed.has("output") && parsed.path("output").isTextual() && parsed.size() == 1) {
                return extractJsonContent(parsed.path("output").asText(), agentName);
            }
            return jsonContent;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    agentName + " output is not valid JSON"
            );
        }
    }

    private WorkflowFailure providerRejection(Outcome outcome, int status, String privateDetail,
                                               Map<String, Object> parameters) {
        String normalized = privateDetail.toLowerCase(Locale.ROOT);
        boolean limited = status == 429 || normalized.contains("rate limit") || normalized.contains("concurrency")
                || normalized.contains("second-level") || normalized.contains("限流") || normalized.contains("频率")
                || normalized.contains("并发");
        String message = limited ? "旧版工作流限流，请稍后重试" : "旧版工作流拒绝请求（状态 " + status + "）";
        return new WorkflowFailure(outcome, message, findUnknownInputParameter(privateDetail, parameters));
    }

    private static final class WorkflowFailure extends BusinessException {
        private final Outcome outcome;
        private final String parameter;

        private WorkflowFailure(Outcome outcome, String message, String parameter) {
            super(ErrorCode.AGENT_RESPONSE_ERROR, message);
            this.outcome = outcome;
            this.parameter = parameter;
        }
    }

    private String extractJsonContent(String content, String agentName) {
        if (!StringUtils.hasText(content)) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), agentName + " returned empty content");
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
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), agentName + " returned content is not JSON");
        }
        return text.substring(start, end + 1);
    }

    private void saveLog(WorkflowInvokeRequest request,
                         String inputJson,
                         String outputJson,
                         Outcome outcome,
                         long costMs) {
        try {
            callLogs.record(request.getRequestId(), request.getAgentName(), inputJson, outputJson, outcome, costMs);
        } catch (Exception e) {
            log.warn("Could not save agent call metadata, requestId={}, errorType={}",
                    request.getRequestId(), e.getClass().getSimpleName());
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return String.valueOf(value);
        }
    }

    @Data
    public static class WorkflowInvokeRequest {
        private String requestId;
        private String agentName;
        private String workflowId;
        private String url;
        private String uidPrefix;
        private String courseName;
        private String courseVersion;
        private Map<String, Object> parameters;
    }

    @Data
    public static class WorkflowInvokeResult {
        private String rawResponse;
        private String outputJson;
    }
}
