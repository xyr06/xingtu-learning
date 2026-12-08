package com.a3.multi_agent_backend.agent.course;

import com.a3.multi_agent_backend.agent.AgentRequest.ExecutionContext;
import com.a3.multi_agent_backend.agent.RunControl;
import com.a3.multi_agent_backend.agent.ToolRegistry.Definition;
import com.a3.multi_agent_backend.agent.ToolRegistry.ReadOnlyTool;
import com.a3.multi_agent_backend.agent.course.CourseQuestionAgent.CourseAccess;
import com.a3.multi_agent_backend.service.CourseEvidenceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.Set;

final class SearchCourseMaterialTool implements ReadOnlyTool {
    private static final Set<String> ARGUMENTS = Set.of("query", "limit");
    private static final Definition DEFINITION = new Definition("search_course_material",
            "在本次已授权的课程版本中检索公开知识点。用简短术语作为查询，返回原文摘要与来源 ID。",
            """
            {"type":"object","properties":{"query":{"type":"string","minLength":1,"maxLength":256},
            "limit":{"type":"integer","minimum":1,"maximum":4}},"required":["query"],"additionalProperties":false}
            """);

    private final CourseAccess course;
    private final CourseEvidenceService evidence;
    private final ObjectMapper json;

    SearchCourseMaterialTool(CourseAccess course, CourseEvidenceService evidence, ObjectMapper json) {
        this.course = course;
        this.evidence = evidence;
        this.json = json;
    }

    @Override
    public Definition definition() {
        return DEFINITION;
    }

    @Override
    public boolean accepts(ObjectNode arguments) {
        var names = arguments.fieldNames();
        while (names.hasNext()) {
            if (!ARGUMENTS.contains(names.next())) {
                return false;
            }
        }
        JsonNode query = arguments.path("query");
        JsonNode limit = arguments.path("limit");
        return query.isTextual() && !query.textValue().isBlank() && query.textValue().length() <= 256
                && (limit.isMissingNode() || (limit.isIntegralNumber() && limit.canConvertToInt()
                && limit.intValue() >= 1 && limit.intValue() <= 4));
    }

    @Override
    public JsonNode read(ObjectNode arguments, ExecutionContext context, RunControl control) {
        if (!course.userId().equals(context.userId())) {
            return json.createObjectNode().put("error", "FORBIDDEN");
        }
        var matches = json.createArrayNode();
        var result = json.createObjectNode()
                .put("courseName", course.courseName())
                .put("courseVersion", course.courseVersion());
        result.set("matches", matches);
        for (Map<String, Object> hit : evidence.retrieve(course.courseName(), course.courseVersion(),
                arguments.path("query").textValue().strip(), arguments.path("limit").asInt(3))) {
            String content = excerpt(hit.get("content"), 900);
            if (!content.isBlank()) {
                matches.addObject()
                        .put("sourceId", (String) hit.get("sourceId"))
                        .put("title", excerpt(hit.get("title"), 150))
                        .put("content", content);
            }
        }
        return result;
    }

    private static String excerpt(Object value, int maxCodePoints) {
        String text = value instanceof String str ? str.strip() : "";
        int length = text.codePointCount(0, text.length());
        return length <= maxCodePoints ? text : text.substring(0, text.offsetByCodePoints(0, maxCodePoints));
    }
}
