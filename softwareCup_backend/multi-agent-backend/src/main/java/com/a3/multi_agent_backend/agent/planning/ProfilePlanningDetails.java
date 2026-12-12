package com.a3.multi_agent_backend.agent.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class ProfilePlanningDetails {
    private static final List<String> PROFILE_FIELDS = List.of("courseName", "learningGoal", "foundationLevel", "weakPoints",
            "deadline", "availableTime", "availableSlots", "resourcePreference", "learningHistory", "recordedLearning");
    private static final List<String> READ_FIELDS = List.of("deadline", "startDate", "dailyMinutes", "weekendMinutes", "availableSlots",
            "recordedLearning", "fieldProvenance", "generationSource", "suggestedTopics", "topicOrigin", "discoveryDetails");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ProfilePlanningDetails(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Map<String, Object> confirmed(String owner, String profileId) {
        String metadata = jdbc.query("""
                SELECT slots_json FROM agent_profile_plan_settings
                WHERE profile_id = ? AND EXISTS (
                    SELECT 1 FROM learning_profile WHERE profile_id = ? AND user_id = ?
                )
                """, (rs, row) -> rs.getString(1), profileId, profileId, owner).stream().findFirst().orElse(null);
        if (metadata == null) return Map.of();
        try {
            Map<String, Object> saved = json.readValue(metadata, new TypeReference<>() {});
            Map<String, Object> result = new LinkedHashMap<>();
            READ_FIELDS.forEach(field -> {
                if (saved.get(field) != null) result.put(field, saved.get(field));
            });
            return result;
        } catch (JsonProcessingException malformed) {
            return Map.of();
        }
    }

    void populate(String owner, Map<String, Object> preview, Map<String, Object> previous) {
        var history = jdbc.queryForMap("""
                SELECT COUNT(DISTINCT d.daily_plan_id) recordedDays, COALESCE(SUM(f.actual_minutes), 0) recordedMinutes
                FROM daily_plan_feedback f JOIN daily_plan d ON d.daily_plan_id = f.daily_plan_id
                JOIN learning_path p ON p.path_id = d.path_id AND p.user_id = f.user_id
                WHERE f.user_id = ? AND f.actual_minutes > 0
                """, owner);
        if (history.get("recordedDays") instanceof Number count && count.intValue() > 0) preview.put("recordedLearning", history);
        else preview.remove("recordedLearning");
        Map<?, ?> priorSources = previous.get("fieldProvenance") instanceof Map<?, ?> map ? map : Map.of();
        Map<String, String> sources = new LinkedHashMap<>();
        for (String field : PROFILE_FIELDS) {
            Object value = preview.get(field);
            String source;
            if (value instanceof List<?> list && list.isEmpty() || "暂不确定".equals(value)) {
                source = "USER_UNSPECIFIED";
            } else if (value == null || value instanceof String text && text.isBlank()) {
                source = "UNKNOWN";
            } else if ("recordedLearning".equals(field)) {
                source = "ACTIVITY";
            } else if ("courseName".equals(field)) {
                source = "USER_REPORTED";
            } else if (java.util.Objects.equals(value, previous.get(field))) {
                source = priorSources.get(field) instanceof String known ? known : "UNKNOWN";
            } else {
                source = "USER_REPORTED";
            }
            sources.put(field, source);
        }
        preview.put("generationSource", "RULE");
        preview.put("fieldProvenance", sources);
    }
}
