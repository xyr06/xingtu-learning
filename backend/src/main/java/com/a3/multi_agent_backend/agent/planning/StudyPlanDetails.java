package com.a3.multi_agent_backend.agent.planning;

import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO.DailyPlanItem;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class StudyPlanDetails {
    private final JdbcTemplate jdbc;

    public StudyPlanDetails(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Map<String, ResourceRef> courseResources(Course course) {
        return jdbc.query("""
                SELECT id, name FROM course_knowledge_point
                WHERE course_name=? AND course_version=? AND summary IS NOT NULL AND TRIM(summary) <> '' ORDER BY id
                """, rs -> {
            Map<String, ResourceRef> result = new LinkedHashMap<>();
            while (rs.next()) result.putIfAbsent(rs.getString("name"), new ResourceRef(rs.getLong("id"), course.id()));
            return result;
        }, course.courseName(), course.courseVersion());
    }

    public Map<String, Object> resource(Course course, long id) {
        return resource(course, id, "TEXT_SUMMARY");
    }

    public Map<String, Object> resource(Course course, long id, String variant) {
        var source = jdbc.query("""
                SELECT id, name, summary FROM course_knowledge_point
                WHERE course_name=? AND course_version=? AND id=? AND summary IS NOT NULL AND TRIM(summary) <> ''
                """, (rs, row) -> Map.<String, Object>of("resourceId", rs.getLong("id"), "courseId", course.id(),
                "title", rs.getString("name"), "summary", rs.getString("summary")),
                course.courseName(), course.courseVersion(), id).stream().findFirst()
                .orElseThrow(() -> new BusinessException(404, "该课程资料已下架或无可阅读内容"));
        if ("TEXT_SUMMARY".equals(variant)) return source;
        var guide = CourseStudyGuides.forTopic(source.get("title").toString());
        if (!"FLOW_GUIDE".equals(variant) || guide == null) throw new BusinessException(404, "此知识点没有对应的流程图解");
        var result = new LinkedHashMap<>(source);
        result.put("flow", guide.flow());
        result.put("variant", variant);
        return result;
    }

    Map<String, Object> stage(String key, int order, String previous, int budget, List<String> topics,
                              String goal, String foundation, Map<String, ResourceRef> resources, PlanPersonalization signals) {
        String focus = String.join("、", topics);
        String priority = signals.focusedTopic(topics);
        var detail = new LinkedHashMap<String, Object>();
        detail.put("milestoneKey", key);
        detail.put("order", order);
        detail.put("prerequisiteKeys", previous == null ? List.of() : List.of(previous));
        detail.put("objective", "围绕「" + clip(goal, 42) + "」完成「" + clip(focus, 70) + "」的学习和自检");
        detail.put("estimatedMinutes", budget);
        detail.put("resources", resourceRefs(topics, resources, signals));
        detail.put("practice", priority != null ? reviewAction(priority, signals)
                : beginner(foundation) ? "用一个例子说明核心概念，再标出易混点" : "完成一道变式并说明每个推理步骤");
        detail.put("completionCriteria", List.of("能独立解释「" + clip(focus, 70) + "」的重点",
                priority == null ? "能核对练习结果并记录待复习项" : criteria(priority, signals)));
        detail.put("personalization", signals.evidence(topics));
        detail.put("generationSource", "RULE");
        detail.put("validation", "VALIDATED");
        return detail;
    }

    void day(DailyPlanItem item, String foundation, String slots, Map<String, ResourceRef> resources,
             PlanPersonalization signals, String activityReview) {
        day(item, foundation, slots, resources, signals, activityReview, null, 0);
    }

    void day(DailyPlanItem item, String foundation, String slots, Map<String, ResourceRef> resources,
             PlanPersonalization signals, String activityReview, DayObjectives objectives, int topicDay) {
        int budget = item.getEstimatedMinutes();
        var detail = new LinkedHashMap<String, Object>();
        detail.put("date", item.getDate().toString());
        detail.put("budgetMinutes", budget);
        detail.put("plannedMinutes", budget);
        detail.put("flexMinutes", 0);
        if (slots != null && !slots.isBlank()) detail.put("availableSlots", slots);
        detail.put("generationSource", "RULE");
        detail.put("validation", "VALIDATED");
        if (objectives != null) {
            detail.put("topicStudyDay", topicDay);
            item.setExpectedOutcome(objectives.studyCheck() + " " + objectives.reviewCheck());
        }
        var blocks = new ArrayList<Map<String, Object>>();
        String knowledge = item.getKnowledgePoint() == null ? "" : item.getKnowledgePoint();
        var topics = new ArrayList<>(PlanPersonalization.topics(knowledge));
        if (activityReview != null && !topics.contains(activityReview)) topics.add(activityReview);
        String priority = activityReview != null ? activityReview : signals.focusedTopic(topics);
        var references = resourceRefs(topics, resources, signals);
        detail.put("personalization", signals.evidence(topics));
        int start = 0;
        for (int index = 0; index < item.getTasks().size(); index++) {
            var task = item.getTasks().get(index);
            int minutes = task.getEstimatedMinutes();
            if ("reading".equals(task.getType()) && objectives != null) task.setTitle(objectives.title() + " · " + clip(knowledge, 58));
            else if ("reading".equals(task.getType()) && "阅读课程资料".equals(task.getTitle())) task.setTitle("梳理课程要点");
            boolean review = "review".equals(task.getType());
            boolean directedReview = review && task.getTitle() != null && task.getTitle().startsWith("复练未完成项");
            String action;
            String criterion;
            if (objectives != null) {
                action = review ? objectives.reviewAction() : objectives.studyAction();
                criterion = review ? objectives.reviewCheck() : objectives.studyCheck();
                if (review && priority != null) action += " " + reviewAction(priority, signals);
                if (!review && topics.stream().anyMatch(topic -> "FLOW_GUIDE".equals(signals.choose(topic).variant()))) {
                    action = "打开流程图解核对步骤。 " + action;
                }
            } else {
                action = review ? (priority == null || directedReview ? task.getDescription() : reviewAction(priority, signals))
                        : studyAction(knowledge, topics, foundation, signals);
                criterion = directedReview ? "独立重做这项未完成任务，并标出原先卡住的步骤。"
                        : review && priority != null ? criteria(priority, signals)
                        : review ? "脱稿复述重点并标记一个待巩固问题" : "完成一条可检查的笔记或习题过程";
            }
            if (objectives != null || review && priority != null && !directedReview) task.setDescription(clip(action, 180));
            blocks.add(block(index, task.getType() == null ? "study" : task.getType(), start, minutes, clip(action, 180),
                    criterion, references));
            start += minutes;
        }
        detail.put("blocks", blocks);
        item.setDayDetail(detail);
    }

    record DayObjectives(String title, String studyAction, String studyCheck, String reviewAction, String reviewCheck) {}

    static DayObjectives objectives(String course, String topic, int ordinal, int total) {
        String focus = "「" + clip(topic, 65) + "」";
        boolean first = ordinal == 1;
        String exercise = total == ordinal ? "综合变式" : "变式 " + (ordinal - 1);
        String kind = course.toLowerCase(java.util.Locale.ROOT);
        if (kind.matches(".*(?:编程|程序设计|python|java|javascript|代码|软件开发).*")) {
            return first ? new DayObjectives("运行最小示例", "运行 " + focus + " 的最小示例，逐步核对变量和输出。",
                    "给出 " + focus + " 的一组输入和实际输出。", "合上示例，独立写出 " + focus + " 的入口与核心语句。",
                    "重新运行 " + focus + " 并解释一处关键语句。")
                    : new DayObjectives("实现" + exercise, "为 " + focus + " 编写" + exercise + "，加入边界输入。",
                    "提交 " + focus + " 的实现及边界结果（" + exercise + "）。", "用失败用例检查 " + focus + " 的" + exercise + "输出。",
                    "为 " + focus + " 的" + exercise + "补上一条可重复的断言。");
        }
        if (kind.matches(".*(?:英语|法语|外语|日语|德语|俄语|西班牙语|韩语|听说|口语).*")) {
            return first ? new DayObjectives("辨音与跟读", "围绕 " + focus + " 听辨或跟读一组基础表达，再复述含义。",
                    "用 " + focus + " 的两组表达准确传达意思。", "盖住范例，朗读并录下自己对 " + focus + " 的一次回答。",
                    "找出 " + focus + " 中一处发音或用词偏差并重说。")
                    : new DayObjectives("情景" + exercise, "围绕 " + focus + " 换一个场景，用完整句问答。",
                    "完成 " + focus + " 的" + exercise + "短对话。", "撤掉脚本，换角色完成 " + focus + " 的" + exercise + "。",
                    "在 " + focus + " 的" + exercise + "中无提示完成一次回应。");
        }
        if (kind.matches(".*(?:会计|财务|记账|簿记).*")) {
            return first ? new DayObjectives("辨认会计规则", "梳理 " + focus + " 的确认规则，跟做一笔基础交易。",
                    "列出 " + focus + " 的科目、方向和金额。", "遮住示范分录，根据业务事实重做 " + focus + " 的分录。",
                    "核平 " + focus + " 的借贷合计并解释方向。")
                    : new DayObjectives("会计" + exercise, "在 " + focus + " 的" + exercise + "中改动一项条件，再写分录。",
                    "核平 " + focus + " 的" + exercise + "并解释变动影响。", "对照规则归纳 " + focus + " 的" + exercise + "中的易错口径。",
                    "重做 " + focus + " 的" + exercise + "，指出纠正了哪一步。");
        }
        return first ? new DayObjectives("梳理概念与示范", "梳理 " + focus + " 的定义和适用条件，跟做一个基础示例。",
                "用 " + focus + " 的一个实例解释适用条件。", "不看示范，说明 " + focus + " 的关键步骤与一个反例。",
                "独立判断 " + focus + " 的规则何时成立。")
                : new DayObjectives("独立完成" + exercise, "改变 " + focus + " 示例的一项条件，独立完成" + exercise + "。",
                "写出 " + focus + " 的" + exercise + "的推理和结论。", "找出 " + focus + " 的" + exercise + "中第一个不满足的条件并改正。",
                "重做 " + focus + " 的" + exercise + "并说明错因。");
    }

    private static Map<String, Object> block(int taskIndex, String type, int offset, int minutes, String action,
                                             String criterion, List<Map<String, Object>> resources) {
        return Map.of("taskIndex", taskIndex, "type", type, "startMinute", offset, "estimatedMinutes", minutes,
                "action", action, "completionCriteria", List.of(criterion), "resources", resources);
    }

    private static String studyAction(String knowledge, List<String> topics, String foundation, PlanPersonalization signals) {
        if (topics.stream().anyMatch(topic -> "FLOW_GUIDE".equals(signals.choose(topic).variant()))) {
            return "打开流程图解，按顺序复述并标注每一步：" + knowledge;
        }
        return (beginner(foundation) ? "阅读课程摘要并写出一个例子：" : "先独立推导，再核对课程摘要：") + knowledge;
    }

    private static String reviewAction(String topic, PlanPersonalization signals) {
        var activity = signals.activity().get(topic);
        if (activity == null) return "优先复习薄弱点「" + topic + "」，脱稿复述并用一个反例自检。";
        return activity.completionRate() == 100
                ? "根据已完成记录，用一道变式检查「" + topic + "」能否迁移应用。"
                : "根据上次未完成记录，把「" + topic + "」拆成两个步骤，先完成一小步再重试。";
    }

    private static String criteria(String topic, PlanPersonalization signals) {
        var activity = signals.activity().get(topic);
        if (activity == null) return "针对自述薄弱点，写出「" + topic + "」的正确顺序和一处易混点。";
        return "对照 " + activity.date() + " 的实际完成率 " + activity.completionRate()
                + "%，提交「" + topic + "」的新解题步骤和一处自检结论。";
    }

    private static List<Map<String, Object>> resourceRefs(List<String> topics, Map<String, ResourceRef> resources,
                                                          PlanPersonalization signals) {
        return topics.stream().distinct().filter(resources::containsKey).limit(3)
                .<Map<String, Object>>map(topic -> {
                    var choice = signals.choose(topic);
                    return Map.of("resourceType", "COURSE_KNOWLEDGE_POINT", "resourceId", resources.get(topic).id(),
                            "courseId", resources.get(topic).courseId(), "title", topic, "variant", choice.variant(),
                            "reason", choice.reason(), "preferenceSource", choice.preference() == null ? "UNKNOWN" : "USER_REPORTED");
                })
                .toList();
    }

    void validate(JsonNode preview, Course course) {
        Map<Long, String> ids = new LinkedHashMap<>();
        courseResources(course).forEach((name, resource) -> ids.put(resource.id(), name));
        Set<String> changedDates = new HashSet<>();
        boolean adjustment = preview.path("changes").isArray();
        for (JsonNode change : preview.path("changes")) {
            if ("KEEP".equals(change.path("kind").asText())) continue;
            changedDates.add(change.path("date").asText());
            if (change.hasNonNull("targetDate")) changedDates.add(change.path("targetDate").asText());
        }
        Set<String> previous = new HashSet<>();
        for (JsonNode milestone : preview.path("learningPath").path("milestones")) {
            JsonNode detail = milestone.path("detail");
            if (!detail.isObject()) continue;
            String key = milestone.path("clientKey").asText();
            if (!key.equals(detail.path("milestoneKey").asText()) || detail.path("estimatedMinutes").asInt(0) < 1
                    || !detail.path("prerequisiteKeys").isArray()) throw invalid();
            for (JsonNode prerequisite : detail.path("prerequisiteKeys")) {
                if (!previous.contains(prerequisite.asText())) throw invalid();
            }
            if (!previous.add(key)) throw invalid();
            validateResources(detail.path("resources"), ids, course.id(), detail.path("materialResources"));
        }
        for (JsonNode day : preview.path("dailyPlans")) {
            if (adjustment && !changedDates.contains(day.path("date").asText())) continue;
            JsonNode detail = day.path("dayDetail");
            if (!detail.isObject()) continue;
            int budget = detail.path("budgetMinutes").asInt(-1);
            int planned = detail.path("plannedMinutes").asInt(-1);
            int flex = detail.path("flexMinutes").asInt(-1);
            if (budget != day.path("estimatedMinutes").asInt() || planned < 0 || flex < 0 || planned + flex != budget
                    || !day.path("date").asText().equals(detail.path("date").asText())) throw invalid();
            int total = 0;
            for (JsonNode block : detail.path("blocks")) {
                int minutes = block.path("estimatedMinutes").asInt();
                if (total != block.path("startMinute").asInt(-1) || minutes < 1) throw invalid();
                total += minutes;
                validateResources(block.path("resources"), ids, course.id(), detail.path("materialResources"));
            }
            if (total != budget) throw invalid();
        }
    }

    private static void validateResources(JsonNode resources, Map<Long, String> ids, long courseId, JsonNode materialResources) {
        for (JsonNode resource : resources) {
            if ("MATERIAL_SEGMENT".equals(resource.path("resourceType").asText())) {
                if (!materialResources.isArray() || java.util.stream.StreamSupport.stream(materialResources.spliterator(), false)
                        .noneMatch(resource::equals)) throw invalid();
                continue;
            }
            String variant = resource.path("variant").asText("TEXT_SUMMARY");
            String title = ids.get(resource.path("resourceId").asLong());
            if (!"COURSE_KNOWLEDGE_POINT".equals(resource.path("resourceType").asText())
                    || !resource.path("courseId").isIntegralNumber() || resource.path("courseId").asLong() != courseId
                    || !resource.path("resourceId").isIntegralNumber() || title == null || !title.equals(resource.path("title").asText())
                    || !("TEXT_SUMMARY".equals(variant) || "FLOW_GUIDE".equals(variant) && CourseStudyGuides.hasFlow(title))) throw invalid();
        }
    }

    record ResourceRef(long id, long courseId) {}

    private static BusinessException invalid() {
        return new BusinessException(409, "规划明细的时间、先修或资源已变化，请重新生成草稿");
    }

    private static boolean beginner(String foundation) {
        return foundation != null && (foundation.contains("零基础") || foundation.contains("入门") || foundation.contains("初学"));
    }

    private static String clip(String text, int limit) {
        if (text == null) return "";
        return text.length() <= limit ? text : text.substring(0, limit);
    }
}
