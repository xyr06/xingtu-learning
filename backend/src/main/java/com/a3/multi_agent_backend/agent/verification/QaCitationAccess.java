package com.a3.multi_agent_backend.agent.verification;

import com.a3.multi_agent_backend.agent.material.AgentMaterialCitationAccess;
import com.a3.multi_agent_backend.agent.retrieval.CourseCitationAccess;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class QaCitationAccess {
    private final AgentMaterialCitationAccess material;
    private final CourseCitationAccess course;
    private final ObjectMapper json;

    public QaCitationAccess(AgentMaterialCitationAccess material, CourseCitationAccess course, ObjectMapper json) {
        this.material = material;
        this.course = course;
        this.json = json;
    }

    public Map<String, Object> source(String owner, JsonNode citation) {
        if (citation == null || !citation.isObject()) return Map.of("status", "INVALID_REQUEST", "message", "引用定位不完整，请重新提问。");
        return switch (citation.path("sourceType").asText()) {
            case "material_segment" -> material.source(owner, citation);
            case "course_knowledge_point" -> course.source(citation);
            default -> Map.of("status", "INVALID_REQUEST", "message", "旧引用缺少原文定位，请重新提问。");
        };
    }

    boolean validMaterials(String owner, List<Map<String, Object>> citations) {
        JsonNode nodes = json.valueToTree(citations);
        for (JsonNode node : nodes) {
            if (!node.path("version").isIntegralNumber() || !node.path("version").canConvertToInt()) return false;
        }
        return material.batch(owner, nodes).allValid();
    }

    public QaAnswer visible(String owner, QaAnswer answer) {
        if (answer == null) return null;
        boolean supported = "SUPPORTED".equals(answer.answerStatus()) || "PARTIAL".equals(answer.answerStatus());
        if (!supported && (answer.citations() == null || answer.citations().isEmpty())) return answer;
        String source = answer.answerSource();
        boolean privateSource = "MATERIAL_LIBRARY".equals(source);
        boolean valid = answer.citations() != null && (privateSource
                ? validMaterials(owner, answer.citations())
                : "COURSE_MATERIAL".equals(source) && course.withheldAnswers(Map.of("answer", answer.citations())).isEmpty());
        if (valid) return answer;
        return new QaAnswer(privateSource ? AgentMaterialCitationAccess.WITHHELD_MESSAGE : CourseCitationAccess.WITHHELD,
                null, "WITHDRAWN", "EVIDENCE_CHANGED", answer.materialStatus(), null, List.of(),
                Map.of("passed", false, "reason", "EVIDENCE_CHANGED"));
    }

    public JsonNode visibleRun(String owner, JsonNode result) {
        if (result == null || !result.has("answerStatus")) return course.visibleRunResult(result);
        QaAnswer stored = json.convertValue(result, QaAnswer.class);
        QaAnswer visible = visible(owner, stored);
        return visible == stored ? result : json.valueToTree(visible);
    }

    public QaAnswer visibleMessage(String owner, String stored) {
        if (stored == null) return null;
        try {
            return visible(owner, json.readValue(stored, QaAnswer.class));
        } catch (JsonProcessingException malformed) {
            return new QaAnswer(CourseCitationAccess.WITHHELD, null, "WITHDRAWN", "EVIDENCE_CHANGED", null,
                    null, List.of(), Map.of("passed", false, "reason", "EVIDENCE_CHANGED"));
        }
    }
}
