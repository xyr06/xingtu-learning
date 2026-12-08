package com.a3.multi_agent_backend.service.agent;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class LearningAssessmentAgentClient {

    private static final String AGENT_NAME = "学习评估智能体";

    @Value("${agent.learning-assessment-url:${agent.path-generate-url}}")
    private String assessmentUrl;

    @Value("${agent.learning-assessment-flow-id:}")
    private String assessmentFlowId;

    private final XfyunWorkflowClient workflowClient;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    public LearningAssessmentAgentClient(XfyunWorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    public Map<String, Object> generate(String requestId,
                                        Map<String, Object> agentInput,
                                        String courseName) {
        if (!StringUtils.hasText(assessmentFlowId)) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "学习评估智能体 flowId 未配置"
            );
        }

        XfyunWorkflowClient.WorkflowInvokeRequest request =
                new XfyunWorkflowClient.WorkflowInvokeRequest();
        request.setRequestId(requestId);
        request.setAgentName(AGENT_NAME);
        request.setWorkflowId(assessmentFlowId);
        request.setUrl(assessmentUrl);
        request.setUidPrefix("assessment");
        request.setCourseName(courseName);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("AGENT_USER_INPUT", toJson(agentInput));
        request.setParameters(parameters);

        String outputJson = workflowClient.invoke(request).getOutputJson();
        return parseResult(outputJson);
    }

    private Map<String, Object> parseResult(String outputJson) {
        try {
            JsonNode node = unwrap(objectMapper.readTree(outputJson));
            if (!node.isObject()) {
                throw new BusinessException(
                        ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                        "学习评估智能体返回结果不是 JSON 对象"
                );
            }
            return objectMapper.convertValue(node, new TypeReference<>() {});
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(
                    ErrorCode.AGENT_RESPONSE_ERROR.getCode(),
                    "学习评估智能体输出格式无效"
            );
        }
    }

    private JsonNode unwrap(JsonNode node) throws Exception {
        if (node == null || node.isNull()) {
            throw new BusinessException(ErrorCode.AGENT_RESPONSE_ERROR.getCode(), "学习评估智能体结果为空");
        }
        if (node.isTextual()) {
            return unwrap(objectMapper.readTree(extractJson(node.asText())));
        }
        for (String field : new String[]{"assessment", "data", "result", "output"}) {
            if (node.has(field) && node.path(field).isObject()) {
                return unwrap(node.path(field));
            }
            if (node.has(field) && node.path(field).isTextual()) {
                return unwrap(node.path(field));
            }
        }
        return node;
    }

    private String extractJson(String text) {
        String value = text == null ? "" : text.trim();
        if (value.startsWith("```json")) value = value.substring(7).trim();
        else if (value.startsWith("```")) value = value.substring(3).trim();
        if (value.endsWith("```")) value = value.substring(0, value.length() - 3).trim();
        int start = value.indexOf('{');
        int end = value.lastIndexOf('}');
        return start >= 0 && end > start ? value.substring(start, end + 1) : value;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR.getCode(), "学习评估请求序列化失败");
        }
    }
}
