package com.a3.multi_agent_backend.model.vo;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class CourseKnowledgeResultVO {

    private String courseName;

    private String courseVersion;

    @JsonAlias({"chapter", "chapterList", "chapter_list", "courseChapters", "course_chapters"})
    private List<Chapter> chapters;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Chapter {
        @JsonAlias({"chapter_no", "chapterId", "chapter_id", "id"})
        private Integer chapterNo;

        @JsonAlias({"chapter_title", "title"})
        private String chapterTitle;

        @JsonAlias({"chapter_summary", "summary", "description"})
        private String chapterSummary;

        @JsonAlias({"knowledge_points", "knowledgePointList", "knowledge_point_list", "points"})
        private List<KnowledgePoint> knowledgePoints;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class KnowledgePoint {
        @JsonAlias({"knowledgePointName", "knowledge_point_name", "knowledgePoint", "knowledge_point", "pointName", "title"})
        private String name;

        @JsonAlias({"description", "explanation"})
        private String summary;

        private String difficulty;

        private String importance;

        @JsonAlias({"pre_points", "prePoints", "prerequisitePoints", "prerequisite_points"})
        private List<String> prerequisites;

        @JsonAlias({"next_points", "nextKnowledgePoints", "next_knowledge_points"})
        private List<String> nextPoints;

        @JsonAlias({"common_mistakes", "mistakes"})
        private List<String> commonMistakes;

        @JsonAlias({"resource_types", "resources"})
        private List<String> resourceTypes;
    }
}
