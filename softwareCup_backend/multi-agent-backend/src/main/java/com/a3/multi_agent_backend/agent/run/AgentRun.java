package com.a3.multi_agent_backend.agent.run;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class AgentRun {
    private AgentRun() {
    }

    public enum Status {
        QUEUED, RUNNING, WAITING_INPUT, WAITING_CONFIRMATION, SUCCEEDED, FAILED, CANCELLED, EXPIRED;

        public boolean terminal() {
            return this == SUCCEEDED || this == FAILED || this == CANCELLED || this == EXPIRED;
        }
    }

    public enum Mode {
        AUTO, LEARNING_QA, PROFILE, LEARNING_PATH, DAILY_PLAN, FEEDBACK_ADJUSTMENT, CHAT, PROFILE_UPDATE, PATH_UPDATE;

        public boolean requiresTask() {
            return this == LEARNING_PATH || this == DAILY_PLAN || this == FEEDBACK_ADJUSTMENT
                    || this == PROFILE_UPDATE || this == PATH_UPDATE;
        }

        @JsonCreator
        public static Mode parse(String value) {
            return value == null ? null : valueOf(value.toUpperCase(Locale.ROOT));
        }

        @JsonValue
        public String apiName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Create(@NotBlank @Size(max = 64) String clientRequestId,
                         @Size(max = 32) String sessionId,
                         @NotBlank @Size(max = 2000) String message,
                         @Positive Long courseId,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Mode mode,
                         @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 32) String targetTaskId,
                         @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Planning planning) {
        public Create(String clientRequestId, String sessionId, String message, Long courseId) {
            this(clientRequestId, sessionId, message, courseId, null, null, null);
        }
    }

    public record Input(@NotBlank @Size(max = 36) String questionId,
                        @Positive long expectedVersion,
                        @Positive Long courseId,
                        @JsonInclude(JsonInclude.Include.NON_NULL) @Valid Planning planning,
                        @JsonInclude(JsonInclude.Include.NON_NULL) Mode mode,
                        @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 32) String targetTaskId) {
        public Input(String questionId, long expectedVersion, Long courseId) {
            this(questionId, expectedVersion, courseId, null, null, null);
        }

        public Input(String questionId, long expectedVersion, Long courseId, Planning planning) {
            this(questionId, expectedVersion, courseId, planning, null, null);
        }
    }

    public record Planning(@Size(max = 240) String goal, @Size(max = 50) String foundation,
                           LocalDate deadline, @Min(5) @Max(240) Integer dailyMinutes,
                           LocalDate startDate, @Min(5) @Max(240) Integer weekendMinutes,
                           @Size(max = 8) List<@NotBlank @Size(max = 70) String> weakPoints,
                           @Size(max = 8) List<@NotBlank @Size(max = 70) String> preferences,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Valid ReviewMove reviewMove,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 240) String learningHistory,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 140) String availableSlots,
                           @JsonInclude(JsonInclude.Include.NON_NULL) @Size(max = 80) String courseName,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Discovery discovery) {
        public Planning(String goal, String foundation, LocalDate deadline, Integer dailyMinutes,
                        LocalDate startDate, Integer weekendMinutes, List<String> weakPoints, List<String> preferences,
                        ReviewMove reviewMove, String learningHistory, String availableSlots, String courseName) {
            this(goal, foundation, deadline, dailyMinutes, startDate, weekendMinutes, weakPoints, preferences,
                    reviewMove, learningHistory, availableSlots, courseName, null);
        }
        public Planning withDiscovery(Discovery value) {
            return new Planning(goal, foundation, deadline, dailyMinutes, startDate, weekendMinutes, weakPoints,
                    preferences, reviewMove, learningHistory, availableSlots, courseName, value);
        }
        public Planning(String goal, String foundation, LocalDate deadline, Integer dailyMinutes,
                        LocalDate startDate, Integer weekendMinutes, List<String> weakPoints, List<String> preferences,
                        ReviewMove reviewMove, String learningHistory, String availableSlots) {
            this(goal, foundation, deadline, dailyMinutes, startDate, weekendMinutes, weakPoints, preferences,
                    reviewMove, learningHistory, availableSlots, null);
        }

        public Planning withCourseName(String name) {
            return new Planning(goal, foundation, deadline, dailyMinutes, startDate, weekendMinutes, weakPoints,
                    preferences, reviewMove, learningHistory, availableSlots, name, discovery);
        }
        public Planning(String goal, String foundation, LocalDate deadline, Integer dailyMinutes,
                        LocalDate startDate, Integer weekendMinutes, List<String> weakPoints, List<String> preferences, ReviewMove reviewMove) {
            this(goal, foundation, deadline, dailyMinutes, startDate, weekendMinutes, weakPoints, preferences, reviewMove, null, null);
        }
        public Planning(String goal, String foundation, LocalDate deadline, Integer dailyMinutes,
                        LocalDate startDate, Integer weekendMinutes, List<String> weakPoints, List<String> preferences) {
            this(goal, foundation, deadline, dailyMinutes, startDate, weekendMinutes, weakPoints, preferences, null);
        }

        public Planning merge(Planning input) {
            if (input == null) {
                return this;
            }
            return new Planning(keep(goal, input.goal), keep(foundation, input.foundation),
                    keep(deadline, input.deadline), keep(dailyMinutes, input.dailyMinutes),
                    keep(startDate, input.startDate), keep(weekendMinutes, input.weekendMinutes),
                    keep(weakPoints, input.weakPoints), keep(preferences, input.preferences),
                    keep(reviewMove, input.reviewMove), keep(learningHistory, input.learningHistory), keep(availableSlots, input.availableSlots),
                    keep(courseName, input.courseName), keep(discovery, input.discovery));
        }

        private static <T> T keep(T old, T updated) {
            return updated == null ? old : updated;
        }
    }

    public record DiscoveryQuestion(String field, String question) { }
    public record Discovery(List<DiscoveryQuestion> questions, Map<String, String> answers, boolean reviewed) {
        public Discovery(List<DiscoveryQuestion> questions, Map<String,String> answers) { this(questions,answers,true); }
        public Discovery {
            questions = questions == null ? List.of() : List.copyOf(questions);
            answers = answers == null ? Map.of() : Map.copyOf(answers);
            if(questions.size()>3 || answers.size()>3 || questions.stream().anyMatch(q -> q==null || q.question()==null
                    || q.question().length()>100 || !List.of("examScope","weakPoints","materials").contains(q.field()))
                    || answers.values().stream().anyMatch(value -> value.length()>500))
                throw new IllegalArgumentException("Invalid profile discovery");
        }
        public DiscoveryQuestion next() {
            return questions.stream().filter(q -> !answers.containsKey(q.field())).findFirst().orElse(null);
        }
        public Discovery answer(String value) {
            var next = next();
            if (next == null) return this;
            var updated = new java.util.LinkedHashMap<>(answers);
            updated.put(next.field(), value);
            return new Discovery(questions, Map.copyOf(updated), reviewed);
        }
    }

    public record ReviewMove(@NotNull LocalDate from, @NotNull LocalDate to) {
    }

    public record Confirm(@NotBlank @Size(max = 36) String draftId,
                          @Positive long draftVersion,
                          @NotBlank @Size(max = 64) String baseVersion) {
    }

    public record Draft(String draftId, long draftVersion, String baseVersion, Mode mode, Long courseId,
                        String taskId, Map<String, Object> preview) {
    }

    public record View(String runId, String sessionId, Status status, long version, long lastEventSeq,
                       int attempts, Instant expiresAt, NextAction nextAction, JsonNode result, String error,
                       boolean historyCleared) {
    }

    public record NextAction(String questionId, String prompt, List<String> fields) {
    }

    public record Event(String runId, long eventSeq, Instant timestamp, String type, JsonNode payload) {
    }

    public record Activity(String runId, String sessionId, Status status, Mode mode, Instant createdAt) {
    }

    public record Trace(List<Event> events, long elapsedMs, Long firstStageMs, int attempts, Integer modelCalls,
                        boolean historyCleared) {
    }
}
