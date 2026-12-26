package com.a3.multi_agent_backend.agent.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class ProfilePlanningDetails {
    private static final List<String> PROFILE_FIELDS = List.of("courseName", "learningGoal", "foundationLevel", "weakPoints",
            "deadline", "availableTime", "availableSlots", "resourcePreference", "learningHistory", "recordedLearning");
    private static final List<String> READ_FIELDS = List.of("deadline", "startDate", "dailyMinutes", "weekendMinutes", "availableSlots", "examDate", "weekdaysOnly", "learningDays", "totalBudgetMinutes", "firstLearningDate", "lastLearningDate",
            "recordedLearning", "fieldProvenance", "generationSource", "suggestedTopics", "topicOrigin", "discoveryDetails",
            "profileSummary", "linkedMaterials", "topicGuidance", "planningRationale", "planningContextHash", "learningObservations");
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
            if (result.get("weekendMinutes") instanceof Number minutes) {
                result.put("weekdaysOnly", minutes.intValue() == 0);
            }
            if(saved.get("courseName") instanceof String course)
                result.put("learningObservations",observations(owner,course));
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
                JOIN learning_profile lp ON lp.profile_id=p.profile_id AND lp.user_id=p.user_id
                WHERE f.user_id = ? AND lp.course_name=? AND f.actual_minutes > 0
                """, owner, preview.get("courseName"));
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

    public List<Map<String, Object>> observations(String owner, String courseName) {
        return jdbc.query("""
            SELECT d.knowledge_point,d.plan_date,f.completion_rate,f.actual_minutes,f.difficulty,f.quality,f.feedback
            FROM daily_plan_feedback f JOIN daily_plan d ON d.daily_plan_id=f.daily_plan_id
            JOIN learning_path p ON p.path_id=d.path_id AND p.user_id=f.user_id
            JOIN learning_profile lp ON lp.profile_id=p.profile_id AND lp.user_id=p.user_id
            WHERE f.user_id=? AND lp.course_name=? AND f.completion_rate IS NOT NULL ORDER BY d.plan_date DESC,f.create_time DESC LIMIT 8
            """, (rs,row)->{
                Map<String,Object> observation=new LinkedHashMap<>();
                observation.put("topic",Objects.toString(rs.getString("knowledge_point"),"课程学习"));
                observation.put("date",rs.getDate("plan_date").toLocalDate().toString());
                observation.put("completionRate",rs.getInt("completion_rate"));
                observation.put("actualMinutes",rs.getObject("actual_minutes"));
                observation.put("source","ACTIVITY");
                for(String field:List.of("difficulty","quality","feedback")) {
                    String value=rs.getString(field);
                    if(value!=null)observation.put(field,value.substring(0,Math.min(400,value.length())));
                }
                return observation;
            },owner,courseName);
    }
}
