package com.a3.multi_agent_backend.service.agent;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class CourseKnowledgeAgentClient {

    private static final String AGENT_NAME = "course_knowledge_agent";
    private static final String AGENT_USER_INPUT = "\u89e3\u6790\u8bfe\u7a0b\u77e5\u8bc6\u7ed3\u6784";

    @Value("${agent.course-knowledge-url:${agent.profile-build-url}}")
    private String courseKnowledgeUrl;

    @Value("${agent.course-knowledge-flow-id:}")
    private String courseKnowledgeFlowId;

    private final XfyunWorkflowClient workflowClient;

    public CourseKnowledgeAgentClient(XfyunWorkflowClient workflowClient) {
        this.workflowClient = workflowClient;
    }

    public String run(String requestId, String courseName, String courseVersion, List<Integer> chapterRange) {
        return run(requestId, courseName, courseVersion, chapterRange, null);
    }

    public String run(String requestId,
                      String courseName,
                      String courseVersion,
                      List<Integer> chapterRange,
                      Integer currentChapterNo) {
        String chapterId = currentChapterNo == null
                ? buildChapterId(chapterRange)
                : String.valueOf(currentChapterNo);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("AGENT_USER_INPUT", AGENT_USER_INPUT);
        parameters.put("chapter_id", chapterId);

        XfyunWorkflowClient.WorkflowInvokeRequest request = new XfyunWorkflowClient.WorkflowInvokeRequest();
        request.setRequestId(requestId);
        request.setAgentName(AGENT_NAME);
        request.setWorkflowId(courseKnowledgeFlowId);
        request.setUrl(courseKnowledgeUrl);
        request.setUidPrefix("course");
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
}
