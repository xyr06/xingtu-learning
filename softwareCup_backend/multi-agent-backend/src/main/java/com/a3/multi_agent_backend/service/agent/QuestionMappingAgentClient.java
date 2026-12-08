package com.a3.multi_agent_backend.service.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class QuestionMappingAgentClient {

    private static final String AGENT_NAME = "question_mapping_agent";
    private static final String AGENT_USER_INPUT = "\u6574\u7406\u4e60\u9898\u6620\u5c04";

    @Value("${agent.question-mapping-url:${agent.profile-build-url}}")
    private String questionMappingUrl;

    @Value("${agent.question-mapping-flow-id:}")
    private String questionMappingFlowId;

    private final XfyunWorkflowClient workflowClient;

    public QuestionMappingAgentClient(XfyunWorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    public String run(String requestId,
                      String courseName,
                      String courseVersion,
                      List<Integer> chapterRange,
                      List<String> knowledgePoints) {
        return run(requestId, courseName, courseVersion, chapterRange, null, knowledgePoints);
    }

    public String run(String requestId,
                      String courseName,
                      String courseVersion,
                      List<Integer> chapterRange,
                      Integer currentChapterNo,
                      List<String> knowledgePoints) {
        String chapterId = currentChapterNo == null
                ? buildChapterId(chapterRange)
                : String.valueOf(currentChapterNo);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("AGENT_USER_INPUT", AGENT_USER_INPUT);
        parameters.put("knowledge_point", buildKnowledgePointInput(knowledgePoints));
        parameters.put("chapter_id", chapterId);

        XfyunWorkflowClient.WorkflowInvokeRequest request = new XfyunWorkflowClient.WorkflowInvokeRequest();
        request.setRequestId(requestId);
        request.setAgentName(AGENT_NAME);
        request.setWorkflowId(questionMappingFlowId);
        request.setUrl(questionMappingUrl);
        request.setUidPrefix("question");
        request.setCourseName(courseName);
        request.setCourseVersion(courseVersion);
        request.setParameters(parameters);

        return workflowClient.invoke(request).getOutputJson();
    }

    private String buildChapterId(List<Integer> chapterRange) {
        if (chapterRange == null || chapterRange.isEmpty()) {
            return "all";
        }
        return String.join(",", chapterRange.stream().map(String::valueOf).toList());
    }

    private String buildKnowledgePointInput(List<String> knowledgePoints) {
        if (knowledgePoints == null || knowledgePoints.isEmpty()) {
            return "";
        }
        return String.join(", ", knowledgePoints);
    }
}
