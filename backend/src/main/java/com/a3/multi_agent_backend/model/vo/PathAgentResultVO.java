package com.a3.multi_agent_backend.model.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class PathAgentResultVO {

    @JsonAlias("schema_version")
    private String schemaVersion;

    @JsonProperty("is_valid")
    @JsonAlias("isValid")
    private Boolean isValid;

    private String message;

    @JsonAlias("generation_summary")
    private String generationSummary;

    @JsonAlias("phase_goal")
    private PhaseGoal phaseGoal;

    @JsonAlias("learning_path")
    private LearningPathData learningPath;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PhaseGoal {
        @JsonAlias("course_name")
        private String courseName;
        private String title;
        private String goal;
        @JsonAlias("foundation_level")
        private String foundationLevel;
        @JsonAlias("planned_days")
        private Integer plannedDays;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class LearningPathData {
        private String overview;

        @JsonFormat(pattern = "yyyy-MM-dd")
        @JsonAlias("start_date")
        private LocalDate startDate;

        @JsonFormat(pattern = "yyyy-MM-dd")
        @JsonAlias("end_date")
        private LocalDate endDate;

        private List<Milestone> milestones;
        @JsonAlias("daily_plans")
        private List<DailyPlanItem> dailyPlans;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Milestone {
        @JsonAlias("client_key")
        private String clientKey;
        private String type;
        private String title;
        private String target;
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        private Map<String, Object> detail;

        @JsonFormat(pattern = "yyyy-MM-dd")
        @JsonAlias("plan_date")
        private LocalDate planDate;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DailyPlanItem {
        @JsonFormat(pattern = "yyyy-MM-dd")
        private LocalDate date;

        @JsonAlias("milestone_key")
        private String milestoneKey;
        private String title;
        @JsonAlias("knowledge_point")
        private String knowledgePoint;
        private List<Task> tasks;
        @JsonAlias("estimated_minutes")
        private Integer estimatedMinutes;

        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        private Map<String, Object> dayDetail;
        @JsonAlias("expected_outcome")
        private String expectedOutcome;
        @JsonAlias("resource_suggestions")
        private List<ResourceSuggestion> resourceSuggestions;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Task {
        private String type;
        private String title;
        private String description;
        @JsonAlias("estimated_minutes")
        private Integer estimatedMinutes;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResourceSuggestion {
        private String type;
        private String topic;
    }
}
