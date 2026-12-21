package com.a3.multi_agent_backend.agent.planning;

import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

record PlanPersonalization(Map<String, String> weaknesses, Map<String, Activity> activity,
                           List<String> preferences, List<String> notes) {
    private static final Map<String, String> ALIASES = Map.of(
            "tcp三次握手", "TCP连接管理", "三次握手", "TCP连接管理",
            "dns解析", "DNS域名解析", "域名解析", "DNS域名解析");

    static PlanPersonalization from(List<String> weakPoints, List<String> preferences, List<String> courseTopics,
                                    List<DailyPlan> plans, Map<String, DailyPlanFeedback> feedback, LocalDate today) {
        var byName = new LinkedHashMap<String, String>();
        courseTopics.forEach(topic -> byName.put(normalize(topic), topic));
        Map<String, String> weaknesses = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        for (String field : weakPoints) {
            String normalized = normalize(field);
            String match = byName.get(normalized);
            if (match == null && ALIASES.containsKey(normalized)) match = byName.get(normalize(ALIASES.get(normalized)));
            if (match == null) notes.add("本课程未匹配薄弱点「" + field + "」，请核对知识点名称。");
            else weaknesses.putIfAbsent(match, field);
        }
        if (preferences.isEmpty()) notes.add("资源偏好未填写，使用课程文字摘要。");
        Map<String, Activity> activity = new LinkedHashMap<>();
        for (DailyPlan plan : plans) {
            var record = feedback.get(plan.getDailyPlanId());
            var date = plan.getPlanDate();
            if (record == null || record.getCompletionRate() == null || date == null
                    || date.isBefore(today.minusDays(6)) || date.isAfter(today)) continue;
            int rate = record.getCompletionRate();
            if (rate >= 50 && rate < 100) continue;
            for (String topic : topics(plan.getKnowledgePoint())) {
                String name = byName.get(normalize(topic));
                if (name != null) activity.put(name, new Activity(record.getFeedbackId(), date, rate));
            }
        }
        return new PlanPersonalization(weaknesses, activity, preferences, notes);
    }

    static List<String> topics(String values) {
        return values == null ? List.of() : List.of(values.split("、"));
    }

    int priority(String topic) {
        var result = activity.get(topic);
        if (result != null && result.completionRate() < 50) return 2;
        return weaknesses.containsKey(topic) ? 1 : 0;
    }

    String focusedTopic(List<String> topics) {
        return topics.stream().filter(topic -> priority(topic) > 0 || activity.containsKey(topic)).findFirst().orElse(null);
    }

    List<Map<String, Object>> evidence(List<String> topics) {
        List<Map<String, Object>> evidence = new ArrayList<>();
        for (String topic : topics) {
            if (weaknesses.containsKey(topic)) {
                evidence.add(Map.of("source", "USER_REPORTED", "field", "weakPoints", "topic", topic, "value", weaknesses.get(topic)));
            }
            var result = activity.get(topic);
            if (result != null) evidence.add(Map.of("source", "ACTIVITY", "field", "completionRate", "topic", topic,
                    "feedbackId", result.feedbackId(), "date", result.date().toString(), "value", result.completionRate()));
        }
        return evidence;
    }

    ResourceChoice choose(String topic) {
        for (String preference : preferences) {
            String label = normalize(preference);
            if ((label.equals("图解") || label.equals("流程图")) && CourseStudyGuides.hasFlow(topic)) {
                return new ResourceChoice("FLOW_GUIDE", preference, "按画像偏好查看课程知识点流程图解。");
            }
            if (List.of("文字", "文章", "文档", "文字摘要").contains(label)) {
                return new ResourceChoice("TEXT_SUMMARY", preference, "按画像偏好阅读当前课程的文字摘要。");
            }
        }
        if (preferences.isEmpty()) return new ResourceChoice("TEXT_SUMMARY", null, "资源偏好未填写，使用课程文字摘要。");
        return new ResourceChoice("TEXT_SUMMARY", String.join("、", preferences),
                "此知识点没有可打开的「" + String.join("、", preferences) + "」资源，使用课程文字摘要。");
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{IsHan}\\p{L}\\p{N}]", "");
    }

    record ResourceChoice(String variant, String preference, String reason) {}
    record Activity(String feedbackId, LocalDate date, int completionRate) {}
}
