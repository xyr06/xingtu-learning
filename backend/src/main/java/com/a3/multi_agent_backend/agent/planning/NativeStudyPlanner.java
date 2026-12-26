package com.a3.multi_agent_backend.agent.planning;

import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog.Course;
import com.a3.multi_agent_backend.agent.run.AgentRun.Draft;
import com.a3.multi_agent_backend.agent.run.AgentRun.Mode;
import com.a3.multi_agent_backend.agent.run.AgentRun.Planning;
import com.a3.multi_agent_backend.agent.run.AgentRun.ReviewMove;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.common.ErrorCode;
import com.a3.multi_agent_backend.mapper.DailyPlanFeedbackMapper;
import com.a3.multi_agent_backend.mapper.DailyPlanMapper;
import com.a3.multi_agent_backend.model.entity.DailyPlan;
import com.a3.multi_agent_backend.model.entity.DailyPlanFeedback;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO.DailyPlanItem;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO.Task;
import com.a3.multi_agent_backend.service.DailyPlanProtection;
import com.a3.multi_agent_backend.service.LearningPathService;
import com.a3.multi_agent_backend.service.LearningProfileService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class NativeStudyPlanner {
    private static final int MAX_DAYS = 90;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final PublicCourseCatalog catalog;
    private final LearningProfileService profiles;
    private final LearningPathService paths;
    private final DailyPlanMapper dailyPlans;
    private final DailyPlanFeedbackMapper feedback;
    private final ProfilePlanningDetails profileDetails;
    private final StudyPlanDetails planDetails;
    @org.springframework.beans.factory.annotation.Autowired private LearningPlanContext learningContext;
    @org.springframework.beans.factory.annotation.Autowired private ProfileMaterials profileMaterials;
    @org.springframework.beans.factory.annotation.Autowired private com.a3.multi_agent_backend.agent.run.StarConversationAgent conversation;
    @org.springframework.beans.factory.annotation.Value("${agent.conversation.model-enabled:true}") private boolean modelConversation;

    public NativeStudyPlanner(JdbcTemplate jdbc, ObjectMapper json, PublicCourseCatalog catalog,
                              LearningProfileService profiles, LearningPathService paths,
                              DailyPlanMapper dailyPlans, DailyPlanFeedbackMapper feedback, ProfilePlanningDetails profileDetails,
                              StudyPlanDetails planDetails) {
        this.jdbc = jdbc;
        this.json = json;
        this.catalog = catalog;
        this.profiles = profiles;
        this.paths = paths;
        this.dailyPlans = dailyPlans;
        this.feedback = feedback;
        this.profileDetails = profileDetails;
        this.planDetails = planDetails;
    }

    /** Builds a preview from a consistent read-only database snapshot. */
    @Transactional(readOnly = true)
    public Draft prepare(String owner, Mode mode, Long courseId, String taskId, Planning input) {
        LocalDate today = DailyPlanProtection.today();
        if (mode == Mode.PROFILE_UPDATE) return profileUpdate(owner, taskId, input, today);
        if (mode == Mode.PROFILE) {
            Course course = profileCourse(courseId, input.courseName());
            String baseline = profileBaseline(owner, course);
            if (input.deadline().isBefore(today)) {
                throw invalid("学习截止日期不能早于今天");
            }
            Map<String, Object> preview = new LinkedHashMap<>();
            preview.put("courseName", course.courseName());
            preview.put("courseVersion", course.courseVersion());
            if (courseId == null) preview.put("courseSource", "USER_REPORTED");
            preview.put("learningGoal", input.goal());
            preview.put("foundationLevel", input.foundation());
            preview.put("availableTime", learningTime(input.dailyMinutes(), input.weekendMinutes(), input.weekdaysOnly()));
            preview.put("dailyMinutes", input.dailyMinutes());
            if (input.weekendMinutes() != null) preview.put("weekendMinutes", input.weekendMinutes());
            preview.put("deadline", input.deadline().toString());
            preview.put("startDate", (input.startDate()==null ? today : input.startDate()).toString());
            if (input.examDate() != null) preview.put("examDate", input.examDate().toString());
            if (input.weekdaysOnly() != null) preview.put("weekdaysOnly", input.weekdaysOnly());
            populateSchedule(preview);
            if (input.startDate() == null && preview.containsKey("firstLearningDate")) preview.put("startDate", preview.get("firstLearningDate"));
            preview.put("timezone", "Asia/Shanghai");
            if (input.weakPoints() != null) {
                preview.put("weakPoints", input.weakPoints());
            }
            if (input.preferences() != null) {
                preview.put("resourcePreference", input.preferences());
            }
            preview.put("fieldSource", "USER_REPORTED");
            if (input.learningHistory() != null) preview.put("learningHistory", input.learningHistory());
            if (input.availableSlots() != null) preview.put("availableSlots", input.availableSlots());
            if (input.discovery() != null) {
                preview.put("discoveryDetails", input.discovery().answers());
                var dialogue=input.discovery().dialogue();
                if(dialogue!=null) {
                    if(dialogue.summary()!=null)preview.put("profileSummary",dialogue.summary());
                    preview.put("linkedMaterials",profileMaterials.validate(owner,dialogue.materials()));
                }
            }
            profileDetails.populate(owner, preview, Map.of());
            if(preview.containsKey("profileSummary"))preview.put("generationSource","MODEL_ASSISTED");
            addGoalCoverage(preview);
            preview.put("collectedAt", Instant.now().toString());
            return draft(mode, courseId, null, baseline, preview);
        }
        Context context = load(owner, taskId, mode);
        Map<String, Object> preview = switch (mode) {
            case LEARNING_PATH, PATH_UPDATE -> pathPreview(context, input, today, mode == Mode.PATH_UPDATE);
            case DAILY_PLAN -> dailyPreview(context);
            case FEEDBACK_ADJUSTMENT -> adjustmentPreview(context, input, today);
            default -> throw invalid("不支持的规划模式");
        };
        if(context.course().id()==0) preview.put("knowledgeSource","MODEL_SUGGESTED");
        var profileContext=profileDetails.confirmed(owner,context.task().profileId());
        if(profileContext.get("discoveryDetails") instanceof Map<?,?> details) preview.put("discoveryDetails",details);
        if(learningContext!=null)learningContext.enrich(owner,context.task().profileId(),preview);
        return draft(mode, context.course().id()==0 ? null : context.course().id(), taskId, baseline(context, mode, today, owner), preview);
    }

    @Transactional(readOnly = true)
    public Integer confirmedWeekendLimit(String owner, String taskId) {
        var context = load(owner, taskId, Mode.FEEDBACK_ADJUSTMENT);
        Integer existing = context.plans().stream().filter(plan -> {
            if (plan.getPlanDate() == null) return false;
            DayOfWeek day = plan.getPlanDate().getDayOfWeek();
            return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY;
        }).map(DailyPlan::getEstimatedMinutes).filter(java.util.Objects::nonNull).max(Integer::compareTo).orElse(null);
        return existing != null ? existing : context.task().weekendMinutes();
    }

    /** Runs inside the same transaction that locks the Agent run and stores the confirmation receipt. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> confirm(String owner, Draft draft) {
        requireRows("SELECT id FROM `user` WHERE id = ? FOR UPDATE", owner);
        if(learningContext!=null)learningContext.validate(owner,draft.preview());
        LocalDate today = DailyPlanProtection.today();
        if (draft.mode() == Mode.PROFILE_UPDATE) {
            lockTask(owner, draft.taskId());
            var current = currentProfile(owner, draft.taskId());
            assertBase(draft.baseVersion(), profileRevision(current));
            var result = profiles.importProfileDraft(draft.preview(), "update", draft.taskId());
            updateProfileSettings(draft, current.get("profileId").toString());
            return result;
        }
        if (draft.mode() == Mode.PROFILE) {
            if (draft.courseId() != null) lockCourse(draft.courseId());
            Course course = profileCourse(draft.courseId(), (String) draft.preview().get("courseName"));
            assertBase(draft.baseVersion(), profileBaseline(owner, course));
            var deadline = LocalDate.parse(draft.preview().get("deadline").toString());
            if (deadline.isBefore(today)) {
                throw conflict("画像截止日期已过，请重新采集");
            }
            Map<String, Object> committed = profiles.importProfileDraft(draft.preview(), "build", null);
            jdbc.update("""
                    INSERT INTO agent_profile_plan_settings(profile_id, course_id, deadline, daily_minutes, weekend_minutes, slots_json)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, committed.get("profileId"), draft.courseId(), deadline, draft.preview().get("dailyMinutes"),
                    draft.preview().get("weekendMinutes"),
                    encode(draft.preview()));
            return committed;
        }

        lockTask(owner, draft.taskId());
        if(draft.courseId()!=null && draft.courseId()>0) lockCourse(draft.courseId());
        Context current = load(owner, draft.taskId(), draft.mode());
        assertBase(draft.baseVersion(), baseline(current, draft.mode(), today, owner));
        planDetails.validate(json.valueToTree(draft.preview()), current.course());
        if (draft.mode() == Mode.LEARNING_PATH || draft.mode() == Mode.PATH_UPDATE) {
            var path = json.valueToTree(draft.preview()).path("learningPath");
            if (LocalDate.parse(path.path("startDate").asText()).isBefore(today)) {
                throw conflict("路径开始日期已过，请重新生成草稿");
            }
            var result = paths.importPathDraft(draft.taskId(), draft.preview());
            if (learningContext != null) learningContext.savePathMaterialVersions(owner, current.task().profileId(), draft.preview());
            return result;
        }
        var preview = json.valueToTree(draft.preview());
        Set<LocalDate> included = new HashSet<>();
        preview.path("dailyPlans").forEach(day -> included.add(LocalDate.parse(day.path("date").asText())));
        LocalDate end = LocalDate.parse(preview.path("endDate").asText());
        var restDates = current.path().start().datesUntil(end.plusDays(1))
                .filter(date -> !included.contains(date)).collect(java.util.stream.Collectors.toSet());
        return paths.importDailyPlanDraft(draft.taskId(), draft.preview(), restDates);
    }

    private Map<String, Object> pathPreview(Context context, Planning input, LocalDate today, boolean update) {
        if (!update && context.task().pathId() != null) {
            throw conflict("该任务已确认学习路径");
        }
        LocalDate earliest = today;
        if (update) {
            earliest = context.plans().stream()
                    .filter(plan -> DailyPlanProtection.mustPreserve(plan, context.feedback().get(plan.getDailyPlanId()), today))
                    .map(DailyPlan::getPlanDate).filter(java.util.Objects::nonNull).max(LocalDate::compareTo)
                    .map(date -> date.plusDays(1)).filter(date -> date.isAfter(today)).orElse(today);
            if (context.path().start().isAfter(earliest)) earliest = context.path().start();
        }
        LocalDate profileStart = context.task().startDate()==null ? earliest : context.task().startDate();
        LocalDate start = input.startDate() == null ? (profileStart.isAfter(earliest) ? profileStart : earliest) : input.startDate();
        LocalDate end = input.deadline() != null ? input.deadline()
                : update ? context.path().end() : context.task().deadline();
        if (context.task().examDate() != null && !end.isBefore(context.task().examDate())) {
            throw invalid("学习路径必须在考试前结束");
        }
        if (start.isBefore(earliest)) throw invalid("请选择从 " + earliest + " 起的日期以保留已有学习记录");
        int days = days(start, end);
        var calendar = new StudyCalendar(context.task().minutes(), context.task().weekendLimit());
        var studyDates = calendar.learningDates(start, end);
        if (studyDates.isEmpty()) throw invalid("当前学习周期没有可安排任务的日期");
        List<String> topics = context.topics();
        if (update) {
            var earlierTargets = context.milestones().stream().filter(marker -> marker.date().isBefore(start))
                    .map(Marker::target).filter(java.util.Objects::nonNull).toList();
            topics = topics.stream().filter(topic -> earlierTargets.stream().noneMatch(target -> target.contains(topic))).toList();
            if (topics.isEmpty()) topics = List.of("综合复盘");
        }
        // Spread ordered topics over the authorized date range, grouping when the window is short.
        Map<LocalDate, List<String>> byDate = new LinkedHashMap<>();
        for (int index = 0; index < topics.size(); index++) {
            LocalDate date = studyDates.get((int) ((long) index * studyDates.size() / topics.size()));
            byDate.computeIfAbsent(date, ignored -> new ArrayList<>()).add(topics.get(index));
        }
        List<Map<String, Object>> milestones = new ArrayList<>();
        milestones.add(marker("start", "start", "开始学习", "确认学习目标与可用时间", start));
        var resources = planDetails.courseResources(context.course());
        var dates = new ArrayList<>(byDate.keySet());
        int sequence = 0;
        for (var entry : byDate.entrySet()) {
            String targets = String.join("、", entry.getValue());
            LocalDate until = sequence + 1 == dates.size() ? end.plusDays(1) : dates.get(sequence + 1);
            int budget = entry.getKey().datesUntil(until).mapToInt(date -> minutesLimit(date, context.task().minutes(),
                    context.task().weekendLimit())).sum();
            String previous = sequence == 0 ? null : "topic-" + sequence;
            String key = "topic-" + (++sequence);
            var stage = new LinkedHashMap<>(marker(key, "milestone", clip(targets, 98), targets, entry.getKey()));
            stage.put("detail", planDetails.stage(key, sequence, previous, budget, entry.getValue(), context.task().goal(),
                    context.task().foundation(), resources, context.personalization()));
            milestones.add(stage);
        }
        milestones.add(marker("finish", "finish", "完成复盘", "按目标核对掌握情况", end));
        int budget = calendar.totalMinutes(start, end);
        String overview = "%s 至 %s，共 %d 个学习日，合计 %d 分钟。".formatted(start, end, studyDates.size(), budget);
        var payload = new LinkedHashMap<String, Object>(Map.of("isValid", true, "timezone", "Asia/Shanghai",
                "phaseGoal", Map.of("courseName", context.course().courseName(), "title", "课程学习路径",
                        "goal", context.task().goal(), "foundationLevel", context.task().foundation(), "plannedDays", days),
                "learningPath", Map.of("overview", overview, "startDate", start.toString(),
                        "endDate", end.toString(), "milestones", milestones),
                "baseProfileId", context.task().profileId(), "courseVersion", context.course().courseVersion()));
        payload.put("personalizationNotes", context.personalization().notes());
        if (update) {
            payload.put("adaptiveUpdate", true);
            payload.put("basePathId", context.path().id());
            payload.put("originalStartDate", context.path().start().toString());
            payload.put("changeBoundaryDate", start.toString());
        }
        payload.put("weekdayMinutesLimit", context.task().minutes());
        payload.put("weekendMinutesLimit", context.task().weekendLimit());
        payload.put("learningDays", studyDates.size());
        payload.put("totalBudgetMinutes", budget);
        payload.put("lastLearningDate", studyDates.get(studyDates.size() - 1).toString());
        payload.put("generationSource", "RULE");
        return payload;
    }

    private Draft profileUpdate(String owner, String taskId, Planning input, LocalDate today) {
        var current = currentProfile(owner, taskId);
        var preview = new LinkedHashMap<>(current);
        if(input.courseName()!=null && !input.courseName().equals(current.get("courseName")))
            throw invalid("更换课程请创建新的学习画像，当前课程记录会保留");
        if(input.goal()!=null && !input.goal().equals(current.get("learningGoal"))
                && (input.discovery()==null || !input.discovery().answers().containsKey("examScope"))
                && preview.get("discoveryDetails") instanceof Map<?,?> prior) {
            var fresh=new LinkedHashMap<String,Object>();
            prior.forEach((key,value)->{if(!"examScope".equals(key))fresh.put(key.toString(),value);});
            preview.put("discoveryDetails",fresh);
        }
        if (input.goal() != null) preview.put("learningGoal", input.goal());
        if (input.foundation() != null) preview.put("foundationLevel", input.foundation());
        if (input.weakPoints() != null) preview.put("weakPoints", input.weakPoints());
        if (input.preferences() != null) preview.put("resourcePreference", input.preferences());
        if (input.learningHistory() != null) preview.put("learningHistory", input.learningHistory());
        if (input.availableSlots() != null) preview.put("availableSlots", input.availableSlots());
        if (input.dailyMinutes() != null) preview.put("dailyMinutes", input.dailyMinutes());
        if (input.weekendMinutes() != null) preview.put("weekendMinutes", input.weekendMinutes());
        if (input.weekdaysOnly() != null) preview.put("weekdaysOnly", input.weekdaysOnly());
        if (input.examDate() != null) preview.put("examDate", input.examDate().toString());
        if (input.weekendMinutes() == null && input.dailyMinutes() != null && current.get("weekendMinutes") == null
                && !Boolean.TRUE.equals(preview.get("weekdaysOnly")) && input.weekdaysOnly() == null
                && current.get("dailyMinutes") instanceof Integer priorUniform && !input.dailyMinutes().equals(priorUniform)) {
            preview.put("weekendMinutes", priorUniform);
        }
        if ((input.dailyMinutes() != null || input.weekendMinutes() != null)
                && preview.get("dailyMinutes") instanceof Integer weekday) {
            preview.put("availableTime", learningTime(weekday, (Integer) preview.get("weekendMinutes"), (Boolean) preview.get("weekdaysOnly")));
        }
        if (input.deadline() != null) {
            if (input.deadline().isBefore(today)) throw invalid("学习截止日期不能早于今天");
            preview.put("deadline", input.deadline().toString());
        }
        if(input.startDate()!=null)preview.put("startDate",input.startDate().toString());
        if (!preview.containsKey("startDate")) preview.put("startDate", today.toString());
        populateSchedule(preview);
        if(input.discovery()!=null) {
            var answers=new LinkedHashMap<String,Object>();
            if(preview.get("discoveryDetails") instanceof Map<?,?> prior)
                prior.forEach((key,value)->answers.put(key.toString(),value));
            answers.putAll(input.discovery().answers());
            preview.put("discoveryDetails",answers);
            if(input.discovery().dialogue()!=null)
                preview.put("linkedMaterials",profileMaterials.validate(owner,input.discovery().dialogue().materials()));
        }
        // Advice is bound to its original profile facts. Recompute it after a confirmed update.
        for(String key:List.of("topicGuidance","planningRationale","planningContextHash","suggestedTopics","topicOrigin"))preview.remove(key);
        preview.put("baseProfileId", current.get("profileId"));
        profileDetails.populate(owner, preview, current);
        if(modelConversation){preview.put("profileSummary",conversation.profileSummary(preview));preview.put("generationSource","MODEL_ASSISTED");}
        else preview.remove("profileSummary");
        addGoalCoverage(preview);
        Long courseId = catalog.list().stream().filter(course -> course.courseName().equals(current.get("courseName")))
                .map(Course::id).findFirst().orElse(null);
        return draft(Mode.PROFILE_UPDATE, courseId, taskId, profileRevision(current), preview);
    }

    private static void addGoalCoverage(Map<String, Object> preview) {
        if (!(preview.get("startDate") instanceof String start) || !(preview.get("deadline") instanceof String end)) return;
        String goal = Objects.toString(preview.get("learningGoal"), "");
        String note = StudyCalendar.goalCoverageNote(goal, LocalDate.parse(start), LocalDate.parse(end));
        if (note.isEmpty()) return;
        preview.put("profileSummary", "目标：" + goal + "。当前基础：" + preview.get("foundationLevel") + "。" + note);
    }

    private Map<String, Object> currentProfile(String owner, String taskId) {
        var profile = jdbc.query("""
                SELECT p.profile_id, p.course_name, p.learning_goal, p.foundation_level, p.learning_history,
                       p.weak_points, p.cognitive_style, p.error_preference, p.resource_preference, p.available_time,
                       p.update_time
                FROM stage_task t JOIN learning_profile p ON p.profile_id = t.profile_id AND p.user_id = t.user_id
                WHERE t.task_id = ? AND t.user_id = ? AND t.status = 'active'
                """, (rs, index) -> {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("profileId", rs.getString("profile_id"));
            fields.put("courseName", rs.getString("course_name"));
            fields.put("learningGoal", rs.getString("learning_goal"));
            fields.put("foundationLevel", rs.getString("foundation_level"));
            fields.put("learningHistory", rs.getString("learning_history"));
            fields.put("weakPoints", profileList(rs.getString("weak_points")));
            fields.put("cognitiveStyle", rs.getString("cognitive_style"));
            fields.put("errorPreference", profileList(rs.getString("error_preference")));
            fields.put("resourcePreference", profileList(rs.getString("resource_preference")));
            fields.put("availableTime", rs.getString("available_time"));
            // Match MyBatis' LocalDateTime mapping for DATETIME; Timestamp applies the JVM's zone.
            var updated = rs.getObject("update_time", java.time.LocalDateTime.class);
            fields.put("baseProfileUpdatedAt", updated == null ? "" : updated.toString());
            return fields;
        }, taskId, owner).stream().findFirst().orElseThrow(NativeStudyPlanner::notFound);
        var settings = profileSettings(profile.get("profileId").toString());
        if (settings != null) {
            profile.put("deadline", settings.deadline().toString());
            profile.put("dailyMinutes", settings.minutes());
            if (settings.weekendMinutes() != null) profile.put("weekendMinutes", settings.weekendMinutes());
            profile.putAll(profileDetails.confirmed(owner, profile.get("profileId").toString()));
        }
        return profile;
    }

    private ProfileSettings profileSettings(String profileId) {
        return jdbc.query("""
                SELECT course_id, deadline, daily_minutes, weekend_minutes FROM agent_profile_plan_settings WHERE profile_id = ?
                """, (rs, ignored) -> new ProfileSettings(rs.getObject(1, Long.class), rs.getObject(2, LocalDate.class), rs.getInt(3),
                (Integer) rs.getObject(4)),
                profileId).stream().findFirst().orElse(null);
    }

    private static String learningTime(int weekday, Integer weekend, Boolean weekdaysOnly) {
        if (weekend == null && Boolean.TRUE.equals(weekdaysOnly)) return "工作日每天 " + weekday + " 分钟，周末未填（暂不安排）";
        if (weekend == null || weekday == weekend) return "每天 " + weekday + " 分钟";
        return "工作日每天 " + weekday + " 分钟，" + (weekend == 0 ? "周末不学习" : "周末每天 " + weekend + " 分钟");
    }

    private static void populateSchedule(Map<String, Object> preview) {
        if (!(preview.get("dailyMinutes") instanceof Integer weekday) || !(preview.get("deadline") instanceof String deadline)) return;
        LocalDate start = LocalDate.parse(preview.get("startDate").toString());
        LocalDate end = LocalDate.parse(deadline);
        if (preview.get("examDate") instanceof String exam && !end.isBefore(LocalDate.parse(exam))) {
            throw invalid("学习截止日需早于考试日");
        }
        if (end.isBefore(start)) throw invalid("学习截止日期不能早于开始日期");
        if (ChronoUnit.DAYS.between(start, end) >= MAX_DAYS) {
            // Existing profiles may choose a shorter start window when they generate their path.
            for (String key : List.of("firstLearningDate", "lastLearningDate", "learningDays", "totalBudgetMinutes")) preview.remove(key);
            return;
        }
        int weekend = StudyCalendar.weekendLimit(weekday, (Integer) preview.get("weekendMinutes"), (Boolean) preview.get("weekdaysOnly"));
        var calendar = new StudyCalendar(weekday, weekend);
        var dates = calendar.learningDates(start, end);
        if (dates.isEmpty()) throw invalid("当前学习周期没有可安排任务的日期");
        preview.put("firstLearningDate", dates.get(0).toString());
        preview.put("lastLearningDate", dates.get(dates.size() - 1).toString());
        preview.put("learningDays", dates.size());
        preview.put("totalBudgetMinutes", calendar.totalMinutes(start, end));
    }

    private List<String> profileList(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try { return json.readValue(raw, new TypeReference<>() {}); }
        catch (JsonProcessingException malformed) { throw conflict("已有画像格式无法安全更新"); }
    }

    private String profileRevision(Map<String, Object> current) {
        return Bm25CourseRetrieval.sha256(encode(current));
    }

    private void updateProfileSettings(Draft draft, String profileId) {
        Object deadline = draft.preview().get("deadline");
        Object minutes = draft.preview().get("dailyMinutes");
        Object weekend = draft.preview().get("weekendMinutes");
        if (deadline == null || minutes == null) return;
        jdbc.update("""
                INSERT INTO agent_profile_plan_settings(profile_id, course_id, deadline, daily_minutes, weekend_minutes, slots_json)
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE deadline = ?, daily_minutes = ?, weekend_minutes = ?, slots_json = ?
                """, profileId, draft.courseId(), deadline, minutes, weekend, encode(draft.preview()),
                deadline, minutes, weekend, encode(draft.preview()));
    }

    private static Map<String, Object> marker(String key, String type, String title, String target, LocalDate date) {
        return Map.of("clientKey", key, "type", type, "title", title, "target", target, "planDate", date.toString());
    }

    private Map<String, Object> dailyPreview(Context context) {
        if (!context.plans().isEmpty()) {
            throw conflict("该路径已有每日计划，请使用反馈调整");
        }
        var path = context.path();
        int days = days(path.start(), path.end());
        var content = context.milestones().stream().filter(marker -> "milestone".equals(marker.type())).toList();
        List<DailyPlanItem> items = new ArrayList<>();
        var references = planDetails.courseResources(context.course());
        var calendar = new StudyCalendar(context.task().minutes(), context.task().weekendLimit());
        int focus = 0;
        int topicDay = 0;
        int topicDays = 0;
        String currentKey = null;
        for (int index = 0; index < days; index++) {
            LocalDate date = path.start().plusDays(index);
            while (focus + 1 < content.size() && !content.get(focus + 1).date().isAfter(date)) {
                focus++;
            }
            Marker marker = content.isEmpty() ? context.milestones().get(0) : content.get(focus);
            String topic = clip(marker.target(), 128);
            int cap = minutesLimit(date, context.task().minutes(), context.task().weekendLimit());
            if (cap == 0) continue;
            if (!Objects.equals(currentKey, marker.clientKey())) {
                currentKey = marker.clientKey();
                topicDay = 0;
                LocalDate last = focus + 1 < content.size() ? content.get(focus + 1).date().minusDays(1) : path.end();
                topicDays = calendar.learningDates(date, last).size();
            }
            var item = planDay(items.size() + 1, date, marker.clientKey(), topic, cap);
            var objectives = StudyPlanDetails.objectives(context.course().courseName(), topic, ++topicDay, topicDays);
            planDetails.day(item, context.task().foundation(), context.task().slots(), references,
                    context.personalization(), null, objectives, topicDay);
            items.add(item);
        }
        return dailyPayload(context, false, items);
    }

    private Map<String, Object> adjustmentPreview(Context context, Planning input, LocalDate today) {
        if (context.plans().isEmpty()) {
            throw conflict("请先确认每日计划，再根据反馈调整");
        }
        LocalDate oldEnd = context.path().end();
        LocalDate end = input.deadline() == null ? oldEnd : input.deadline();
        if (end.isBefore(oldEnd)) {
            throw invalid("新的结束日期不能早于当前结束日期。保留日期，或选择延期后再分配复习任务。");
        }
        days(context.path().start(), end);
        if (context.task().examDate() != null && !end.isBefore(context.task().examDate())) {
            throw invalid("每日计划必须在考试前结束");
        }
        boolean extending = end.isAfter(oldEnd);
        if (extending && oldEnd.plusDays(1).isBefore(today)) {
            throw conflict("该路径结束已超过一天，无法回填过去的任务。可保留历史并开始新的阶段。");
        }

        long recentIncomplete = context.plans().stream()
                .filter(plan -> !plan.getPlanDate().isBefore(today.minusDays(6)) && !plan.getPlanDate().isAfter(today))
                .map(plan -> context.feedback().get(plan.getDailyPlanId()))
                .filter(value -> value != null && value.getCompletionRate() != null && value.getCompletionRate() < 50)
                .count();
        boolean useRecordedFeedback = input.dailyMinutes() == null && input.weekendMinutes() == null
                && !extending && input.reviewMove() == null;
        if (useRecordedFeedback && recentIncomplete == 0 && context.personalization().activity().isEmpty()) {
            throw conflict("最近七天没有可核验的完成或未完成记录。可手动填写新的时间上限。");
        }
        boolean shrinkForFeedback = useRecordedFeedback && recentIncomplete > 0;
        int defaultMinutes = shrinkForFeedback ? Math.max(5, context.task().minutes() * 3 / 4) : context.task().minutes();
        int weekday = input.dailyMinutes() == null ? defaultMinutes : input.dailyMinutes();
        int defaultWeekend = (shrinkForFeedback && context.task().weekendLimit() > 0 ? Math.max(5, context.task().weekendLimit() * 3 / 4)
                : context.task().weekendLimit());
        int weekend = input.weekendMinutes() != null ? input.weekendMinutes()
                : input.dailyMinutes() != null && context.task().weekendLimit() > 0 ? weekday : defaultWeekend;
        if (weekday > context.task().minutes() || weekend > context.task().weekendLimit()) {
            throw invalid("调整后的每日时长不能超过已确认画像的上限");
        }
        var milestones = new LinkedHashMap<String, Marker>();
        for (Marker marker : context.milestones()) {
            milestones.put(marker.id(), marker);
        }
        var items = new LinkedHashMap<LocalDate, DailyPlanItem>();
        var protectedDates = new HashSet<LocalDate>();
        List<Map<String, Object>> differences = new ArrayList<>();
        int missed = 0;
        for (DailyPlan plan : context.plans()) {
            DailyPlanFeedback recorded = context.feedback().get(plan.getDailyPlanId());
            if (recorded != null && Integer.valueOf(0).equals(recorded.getCompletionRate())) {
                missed++;
            }
            LocalDate date = plan.getPlanDate();
            boolean locked = DailyPlanProtection.mustPreserve(plan, recorded, today);
            if (locked) {
                protectedDates.add(date);
            }
            int cap = minutesLimit(date, weekday, weekend);
            Marker marker = milestones.get(plan.getMilestoneId());
            String key = marker == null ? null : marker.clientKey();
            var item = existing(plan, key);
            items.put(date, item);
            int minutes = plan.getEstimatedMinutes();
            if (!locked && cap == 0) {
                items.remove(date);
                differences.add(diff(date, "REMOVE", minutes, 0, "当天不安排学习"));
            } else if (!locked && minutes > cap) {
                fitMinutes(item, cap);
                String reason = useRecordedFeedback ? "根据最近七天的实际未完成记录下调时间上限"
                        : "按新时间上限缩减尚未开始的任务";
                differences.add(diff(date, "SHRINK", minutes, cap, reason));
            } else {
                differences.add(diff(date, "KEEP", minutes, minutes, locked ? "保留历史或已记录进度" : "符合时间上限"));
            }
        }

        if (input.reviewMove() != null && input.reviewMove().minutes() != null) {
            placeFeedbackReview(context, input.reviewMove(), today, weekday, weekend, protectedDates, items, differences);
        } else if (input.reviewMove() != null) {
            moveReview(input.reviewMove(), oldEnd, end, today, weekday, weekend, protectedDates, items, differences);
        }
        if (extending) {
            var last = items.values().stream().reduce((first, second) -> second).orElseThrow(
                    () -> invalid("调整后至少需要保留一个学习日"));
            for (LocalDate date = oldEnd.plusDays(1); !date.isAfter(end); date = date.plusDays(1)) {
                if (!items.containsKey(date)) {
                    int minutes = Math.min(20, minutesLimit(date, weekday, weekend));
                    if (minutes == 0) continue;
                    var review = task("review", "复盘路径知识点", "在 " + date + " 回顾 "
                            + clip(last.getKnowledgePoint(), 120) + "，记录一个待补问题", minutes);
                    items.put(date, additionalReviewDay(date, last, review));
                }
                differences.add(diff(date, "ADD", 0, items.get(date).getEstimatedMinutes(), "在已确认路径之后补充复习日"));
            }
        }
        Map<LocalDate, String> activityReviews = useRecordedFeedback
                ? placeActivityReviews(context, items, protectedDates, differences) : Map.of();
        if (differences.stream().allMatch(change -> "KEEP".equals(change.get("kind")))) {
            throw conflict("当前未发现可缩减的未开始任务。可检查时间上限、指定复习任务的新日期，或选择延期。");
        }
        var references = planDetails.courseResources(context.course());
        Set<LocalDate> changedDates = new HashSet<>();
        for (var change : differences) {
            if ("KEEP".equals(change.get("kind"))) continue;
            changedDates.add(LocalDate.parse(change.get("date").toString()));
            if (change.get("targetDate") instanceof String target) changedDates.add(LocalDate.parse(target));
        }
        changedDates.stream().filter(date -> items.containsKey(date) && !protectedDates.contains(date)).forEach(date ->
                planDetails.day(items.get(date), context.task().foundation(), context.task().slots(), references,
                        context.personalization(), activityReviews.get(date)));
        var payload = dailyPayload(context, true, items.values().stream()
                .sorted(Comparator.comparing(DailyPlanItem::getDate)).toList());
        payload.put("previousEndDate", oldEnd.toString());
        payload.put("endDate", end.toString());
        payload.put("profileDeadline", context.task().deadline().toString());
        payload.put("changes", differences);
        payload.put("recordedIncompleteDays", missed);
        payload.put("recentIncompleteDays", recentIncomplete);
        return payload;
    }

    private Map<LocalDate, String> placeActivityReviews(Context context, Map<LocalDate, DailyPlanItem> items,
                                                        Set<LocalDate> protectedDates, List<Map<String, Object>> differences) {
        Map<LocalDate, String> reviews = new LinkedHashMap<>();
        context.personalization().activity().forEach((topic, record) -> {
            boolean used = items.values().stream().filter(item -> item.getDayDetail() != null)
                    .map(item -> json.valueToTree(item.getDayDetail()).path("personalization"))
                    .anyMatch(evidence -> java.util.stream.StreamSupport.stream(evidence.spliterator(), false)
                            .anyMatch(entry -> record.feedbackId().equals(entry.path("feedbackId").asText())
                                    && topic.equals(entry.path("topic").asText())));
            if (used) return;
            items.entrySet().stream().filter(entry -> !protectedDates.contains(entry.getKey())
                            && !reviews.containsKey(entry.getKey())
                            && entry.getValue().getTasks().stream().anyMatch(task -> "review".equals(task.getType())))
                    .findFirst().ifPresent(entry -> {
                        LocalDate date = entry.getKey();
                        reviews.put(date, topic);
                        int minutes = entry.getValue().getEstimatedMinutes();
                        for (int index = 0; index < differences.size(); index++) {
                            var change = differences.get(index);
                            if (!date.toString().equals(change.get("date"))) continue;
                            if ("KEEP".equals(change.get("kind"))) {
                                differences.set(index, diff(date, "REFRESH", minutes, minutes, "根据本人实际学习记录更新待复习动作"));
                            }
                            break;
                        }
                    });
        });
        return reviews;
    }

    private static int minutesLimit(LocalDate date, int weekday, int weekend) {
        return new StudyCalendar(weekday, weekend).limit(date);
    }

    public ReviewMove feedbackReview(String owner, String task, int from, int to, int minutes) {
        var plans = load(owner, task, Mode.FEEDBACK_ADJUSTMENT).plans();
        if (from < 1 || to <= from || to > plans.size() || minutes < 1 || minutes > 240) {
            throw invalid("请选择有效的原学习日、更晚的目标学习日和 1 至 240 分钟的复练时长");
        }
        return new ReviewMove(plans.get(from - 1).getPlanDate(), plans.get(to - 1).getPlanDate(), minutes);
    }

    private void placeFeedbackReview(Context context, ReviewMove review, LocalDate today, int weekday, int weekend,
                                     Set<LocalDate> protectedDates, Map<LocalDate, DailyPlanItem> items,
                                     List<Map<String, Object>> changes) {
        var source = items.get(review.from());
        var target = items.get(review.to());
        if (source == null || target == null || !review.to().isAfter(review.from()) || review.to().isBefore(today)
                || protectedDates.contains(review.to())) {
            throw conflict("请选择完成记录之后、尚未开始的学习日安排复练");
        }
        var sourcePlan = context.plans().stream().filter(plan -> review.from().equals(plan.getPlanDate())).findFirst().orElseThrow();
        var evidence = context.feedback().get(sourcePlan.getDailyPlanId());
        if (evidence == null || evidence.getCompletionRate() == null || evidence.getCompletionRate() >= 100) {
            throw conflict("原学习日没有可用于安排复练的未完成反馈");
        }
        int room = minutesLimit(review.to(), weekday, weekend) - review.minutes();
        if (room < target.getTasks().size()) throw conflict("目标学习日的预算不足以安排所选复练时间");
        int before = target.getEstimatedMinutes();
        if (before > room) fitMinutes(target, room);
        var completed = new HashSet<Integer>();
        if (evidence.getCompletedTaskIndexes() != null) {
            try {
                var indexes = json.readValue(evidence.getCompletedTaskIndexes(), new TypeReference<List<Integer>>() {});
                if (indexes != null) completed.addAll(indexes);
            } catch (JsonProcessingException malformed) {
                throw conflict("原学习日的任务进度无法读取，请先核对反馈");
            }
        }
        var pending = new ArrayList<String>();
        for (int index = 0; index < source.getTasks().size(); index++) {
            if (!completed.contains(index)) pending.add(source.getTasks().get(index).getTitle());
        }
        if (pending.isEmpty()) throw conflict("原学习日没有待复练任务");
        String topic = clip(source.getKnowledgePoint(), 100);
        var tasks = new ArrayList<Task>();
        tasks.add(task("review", "复练未完成项 · " + clip(topic, 70), "根据 " + review.from()
                + " 的反馈，先复练「" + topic + "」中的「" + clip(String.join("、", pending), 120) + "」，写出易错步骤。",
                review.minutes()));
        tasks.addAll(target.getTasks());
        target.setTasks(tasks);
        target.setEstimatedMinutes(target.getEstimatedMinutes() + review.minutes());
        changes.removeIf(change -> "KEEP".equals(change.get("kind")) && review.to().toString().equals(change.get("date")));
        changes.add(Map.ofEntries(Map.entry("kind", "REVIEW"), Map.entry("date", review.from().toString()),
                Map.entry("targetDate", review.to().toString()), Map.entry("beforeMinutes", source.getEstimatedMinutes()),
                Map.entry("afterMinutes", source.getEstimatedMinutes()), Map.entry("targetBeforeMinutes", before),
                Map.entry("targetAfterMinutes", target.getEstimatedMinutes()), Map.entry("movedMinutes", review.minutes()),
                Map.entry("feedbackId", evidence.getFeedbackId()), Map.entry("reason", "原学习日完成率 "
                        + evidence.getCompletionRate() + "%，保留原记录；目标日先复练，其余任务按剩余预算继续。")));
    }

    private static void moveReview(ReviewMove move, LocalDate oldEnd, LocalDate end, LocalDate today,
                                   int weekday, int weekend, Set<LocalDate> protectedDates,
                                   Map<LocalDate, DailyPlanItem> items, List<Map<String, Object>> differences) {
        LocalDate from = move.from();
        LocalDate to = move.to();
        DailyPlanItem source = items.get(from);
        if (source == null || from.isBefore(today) || !to.isAfter(from) || to.isAfter(end)) {
            throw invalid("请选择尚未开始的复习日，并移动到更晚的日期。超出当前周期时请同时选择新的结束日期。");
        }
        if (protectedDates.contains(from) || protectedDates.contains(to)) {
            throw conflict("这两个日期中有已开始或已记录进度的日计划。请改选尚未开始的日期。");
        }
        var remaining = new ArrayList<>(source.getTasks());
        var review = remaining.stream().filter(task -> "review".equals(task.getType())).findFirst()
                .orElseThrow(() -> conflict("原日期没有可以移动的复习任务。"));
        remaining.remove(review);
        if (remaining.isEmpty()) {
            throw conflict("原日期只剩这项任务。请选择其他复习日，以保留已有日期的学习安排。");
        }
        int movedMinutes = review.getEstimatedMinutes();
        int destinationCap = minutesLimit(to, weekday, weekend);
        DailyPlanItem destination = items.get(to);
        if (movedMinutes > destinationCap || (destination != null
                && destinationCap - movedMinutes < destination.getTasks().size())) {
            throw conflict("目标日期的时间不足。可选择空闲日期、提高该日期的上限，或延期后再移动。");
        }

        differences.removeIf(change -> "KEEP".equals(change.get("kind"))
                && (from.toString().equals(change.get("date")) || to.toString().equals(change.get("date"))));
        int sourceBefore = source.getEstimatedMinutes();
        source.setTasks(remaining);
        source.setEstimatedMinutes(sourceBefore - movedMinutes);
        int targetBefore = destination == null ? 0 : destination.getEstimatedMinutes();
        if (to.isAfter(oldEnd)) {
            destination = additionalReviewDay(to, source, review);
            items.put(to, destination);
        } else {
            int room = destinationCap - movedMinutes;
            if (targetBefore > room) {
                fitMinutes(destination, room);
                differences.add(diff(to, "SHRINK", targetBefore, room, "缩减目标日已有任务的时长，为移入的复习任务留出时间"));
            }
            var tasks = new ArrayList<>(destination.getTasks());
            tasks.add(review);
            destination.setTasks(tasks);
            destination.setEstimatedMinutes(destination.getEstimatedMinutes() + movedMinutes);
        }
        differences.add(Map.of("kind", "MOVE", "date", from.toString(), "targetDate", to.toString(),
                "beforeMinutes", sourceBefore, "afterMinutes", source.getEstimatedMinutes(),
                "targetBeforeMinutes", targetBefore, "targetAfterMinutes", destination.getEstimatedMinutes(),
                "taskTitle", review.getTitle(), "movedMinutes", movedMinutes,
                "reason", "移动一项复习任务，保留原日期其余安排"));
    }

    private static DailyPlanItem additionalReviewDay(LocalDate date, DailyPlanItem source, Task review) {
        var item = new DailyPlanItem();
        item.setDate(date);
        item.setMilestoneKey(source.getMilestoneKey());
        item.setTitle("补充复习 · " + date);
        item.setKnowledgePoint(source.getKnowledgePoint());
        item.setExpectedOutcome("复述本次主题并确认仍需补习的内容");
        item.setEstimatedMinutes(review.getEstimatedMinutes());
        item.setTasks(List.of(review));
        item.setResourceSuggestions(source.getResourceSuggestions());
        return item;
    }

    private static void fitMinutes(DailyPlanItem day, int minutes) {
        int count = day.getTasks().size();
        if (count == 0 || day.getTasks().stream().anyMatch(task -> task.getEstimatedMinutes() == null
                || task.getEstimatedMinutes() <= 0) || day.getTasks().stream().mapToInt(Task::getEstimatedMinutes).sum()
                != day.getEstimatedMinutes()) {
            throw conflict("已有任务的分钟数与日计划不一致，请先核对已有安排。");
        }
        if (minutes < count) {
            throw conflict("新时间上限不足以保留每项已有任务。可提高上限，或另选日期重新安排。");
        }
        int availableExtras = minutes - count;
        int originalExtras = day.getEstimatedMinutes() - count;
        int used = 0;
        int original = 0;
        for (Task task : day.getTasks()) {
            original += task.getEstimatedMinutes() - 1;
            int cumulative = (int) ((long) original * availableExtras / originalExtras);
            task.setEstimatedMinutes(1 + cumulative - used);
            used = cumulative;
        }
        day.setEstimatedMinutes(minutes);
    }

    private static Map<String, Object> diff(LocalDate date, String kind, int before, int after, String reason) {
        return Map.of("date", date.toString(), "kind", kind, "beforeMinutes", before, "afterMinutes", after, "reason", reason);
    }

    private Map<String, Object> dailyPayload(Context context, boolean update, List<DailyPlanItem> items) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("pathId", context.path().id());
        payload.put("timezone", "Asia/Shanghai");
        payload.put("updateMode", update);
        payload.put("isValid", true);
        if (items.isEmpty()) throw invalid("当前学习周期没有可安排任务的日期");
        payload.put("startDate", context.path().start().toString());
        payload.put("endDate", context.path().end().toString());
        payload.put("learningDays", items.size());
        payload.put("totalBudgetMinutes", items.stream().mapToInt(DailyPlanItem::getEstimatedMinutes).sum());
        payload.put("dailyPlans", items);
        payload.put("dailyMinutesLimit", context.task().minutes());
        payload.put("weekdayMinutesLimit", context.task().minutes());
        payload.put("weekendMinutesLimit", context.task().weekendLimit());
        payload.put("generationSource", "RULE");
        return payload;
    }

    private static DailyPlanItem planDay(int day, LocalDate date, String key, String topic, int minutes) {
        DailyPlanItem item = new DailyPlanItem();
        item.setDate(date);
        item.setMilestoneKey(key);
        item.setTitle("第 " + day + " 天 · " + clip(topic, 90));
        item.setKnowledgePoint(clip(topic, 250));
        item.setExpectedOutcome("写出当天主题的核心要点，并记录一个需要复习的问题");
        item.setEstimatedMinutes(minutes);
        int first = minutes / 2;
        item.setTasks(List.of(task("reading", "梳理课程要点", "第 " + day + " 天梳理 " + clip(topic, 140), first),
                task("review", "独立复述与自检", "核对第 " + day + " 天笔记并圈出不确定点", minutes - first)));
        item.setResourceSuggestions(List.of());
        return item;
    }

    private static Task task(String type, String title, String description, int minutes) {
        Task result = new Task();
        result.setType(type);
        result.setTitle(title);
        result.setDescription(description);
        result.setEstimatedMinutes(minutes);
        return result;
    }

    private DailyPlanItem existing(DailyPlan plan, String key) {
        try {
            DailyPlanItem item = new DailyPlanItem();
            item.setDate(plan.getPlanDate());
            item.setMilestoneKey(key);
            item.setTitle(plan.getTitle());
            item.setKnowledgePoint(plan.getKnowledgePoint());
            item.setExpectedOutcome(plan.getExpectedOutcome());
            item.setEstimatedMinutes(plan.getEstimatedMinutes());
            item.setTasks(json.readValue(plan.getTasks(), new TypeReference<>() {}));
            item.setResourceSuggestions(plan.getResourceSuggestions() == null ? List.of()
                    : json.readValue(plan.getResourceSuggestions(), new TypeReference<>() {}));
            if (plan.getDetailsJson() != null) item.setDayDetail(json.readValue(plan.getDetailsJson(), new TypeReference<>() {}));
            return item;
        } catch (JsonProcessingException invalid) {
            throw conflict("已有每日计划格式无法安全调整");
        }
    }

    private void lockTask(String owner, String id) {
        var rows = jdbc.queryForList("""
                SELECT profile_id, path_id FROM stage_task WHERE task_id = ? AND user_id = ? FOR UPDATE
                """, id, owner);
        if (rows.isEmpty()) {
            throw notFound();
        }
        requireRows("SELECT profile_id FROM learning_profile WHERE profile_id = ? AND user_id = ? FOR UPDATE",
                rows.get(0).get("profile_id"), owner);
        Object pathId = rows.get(0).get("path_id");
        if (pathId != null) {
            requireRows("SELECT path_id FROM learning_path WHERE path_id = ? AND user_id = ? FOR UPDATE", pathId, owner);
            jdbc.queryForList("SELECT daily_plan_id FROM daily_plan WHERE path_id = ? FOR UPDATE", String.class, pathId);
        }
    }

    private void lockCourse(Long id) {
        requireRows("SELECT id FROM course_knowledge_graph WHERE id = ? FOR SHARE", id);
    }

    private void requireRows(String statement, Object... parameters) {
        if (jdbc.queryForList(statement, parameters).isEmpty()) {
            throw notFound();
        }
    }

    private Context load(String owner, String id, Mode mode) {
        var tasks = jdbc.query("""
                SELECT task_id, profile_id, path_id FROM stage_task
                WHERE task_id = ? AND user_id = ? AND status = 'active'
                """, (rs, ignored) -> new TaskReference(rs.getString(1), rs.getString(2), rs.getString(3)), id, owner);
        if (tasks.isEmpty()) {
            throw notFound();
        }
        TaskReference ref = tasks.get(0);
        var profileRows = jdbc.query("""
                SELECT learning_goal, foundation_level, update_time, weak_points, resource_preference, course_name FROM learning_profile
                WHERE profile_id = ? AND user_id = ?
                """, (rs, ignored) -> new ProfileFields(rs.getString(1), rs.getString(2), rs.getString(3),
                        profileList(rs.getString(4)), profileList(rs.getString(5)), rs.getString(6)),
                ref.profileId(), owner);
        var configuration = profileSettings(ref.profileId());
        if (profileRows.isEmpty()) throw notFound();
        if (configuration == null) {
            throw conflict("请先更新画像，填写学习截止日期和每天可学习的时间");
        }
        ProfileFields profile = profileRows.get(0);
        var confirmedDetails = profileDetails.confirmed(owner, ref.profileId());
        Object slots = confirmedDetails.get("availableSlots");
        var task = new StudyTask(ref.id(), ref.profileId(), ref.pathId(), profile.goal(), profile.foundation(),
                profile.updated(), configuration.courseId(), configuration.deadline(), configuration.minutes(), configuration.weekendMinutes(),
                slots instanceof String text ? text : null,
                confirmedDetails.get("startDate") instanceof String date ? LocalDate.parse(date) : null,
                confirmedDetails.get("examDate") instanceof String exam ? LocalDate.parse(exam) : null,
                Boolean.TRUE.equals(confirmedDetails.get("weekdaysOnly")));
        Course course = profileCourse(task.courseId(), profile.courseName());
        Map<String,Set<String>> dependencies;
        List<?> selectedTopics = List.of();
        if ((course.id() == 0 || "MATERIAL_SCOPED".equals(confirmedDetails.get("topicOrigin")))
                && confirmedDetails.get("suggestedTopics") instanceof List<?> topics && !topics.isEmpty()) {
            selectedTopics = topics;
        } else if (learningContext != null && (mode == Mode.LEARNING_PATH || mode == Mode.PATH_UPDATE)) {
            selectedTopics = learningContext.scopedTopics(owner, profile.goal(), profile.foundation(), confirmedDetails);
        }
        if (!selectedTopics.isEmpty()) {
            dependencies=new LinkedHashMap<>();
            for(var topic:selectedTopics) if(topic instanceof String name && !name.isBlank()) dependencies.put(name,new LinkedHashSet<>());
        } else dependencies=courseDependencies(course);
        LocalDate today = DailyPlanProtection.today();
        if (mode == Mode.LEARNING_PATH) {
            var signals = PlanPersonalization.from(profile.weakPoints(), profile.preferences(),
                    List.copyOf(dependencies.keySet()), List.of(), Map.of(), today);
            return new Context(task, course, orderedTopics(dependencies, signals), null, List.of(), List.of(), Map.of(), signals);
        }
        var current = jdbc.query("""
                SELECT path_id, start_date, end_date, version FROM learning_path
                WHERE path_id = ? AND user_id = ? AND is_current = 1
                """, (rs, ignored) -> new Path(rs.getString(1), rs.getObject(2, LocalDate.class),
                rs.getObject(3, LocalDate.class), rs.getInt(4)), task.pathId(), owner);
        if (current.isEmpty()) {
            throw conflict("请先确认学习路径");
        }
        Path path = current.get(0);
        var milestones = jdbc.query("""
                SELECT milestone_id, client_key, type, target, plan_date FROM learning_path_milestone
                WHERE path_id = ? ORDER BY sort_order, milestone_id
                """, (rs, ignored) -> new Marker(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getObject(5, LocalDate.class)), path.id());
        if (milestones.isEmpty()) {
            throw conflict("学习路径缺少里程碑");
        }
        List<DailyPlan> plans = dailyPlans.selectList(new LambdaQueryWrapper<DailyPlan>().eq(DailyPlan::getPathId, path.id())
                .orderByAsc(DailyPlan::getPlanDate, DailyPlan::getDailyPlanId));
        var recorded = new LinkedHashMap<String, DailyPlanFeedback>();
        if (!plans.isEmpty()) {
            feedback.selectList(new LambdaQueryWrapper<DailyPlanFeedback>().eq(DailyPlanFeedback::getUserId, owner)
                    .in(DailyPlanFeedback::getDailyPlanId, plans.stream().map(DailyPlan::getDailyPlanId).toList())
                    .orderByDesc(DailyPlanFeedback::getUpdateTime, DailyPlanFeedback::getFeedbackId))
                    .forEach(entry -> recorded.putIfAbsent(entry.getDailyPlanId(), entry));
        }
        var signals = PlanPersonalization.from(profile.weakPoints(), profile.preferences(),
                List.copyOf(dependencies.keySet()), plans, recorded, today);
        return new Context(task, course, mode == Mode.PATH_UPDATE ? orderedTopics(dependencies, signals) : List.of(),
                path, milestones, plans, recorded, signals);
    }

    private Map<String, Set<String>> courseDependencies(Course course) {
        List<String> points = jdbc.queryForList("""
                SELECT name FROM course_knowledge_point WHERE course_name = ? AND course_version = ?
                ORDER BY chapter_no, id
                """, String.class, course.courseName(), course.courseVersion());
        if (points.isEmpty()) {
            throw conflict(course.id() == 0 ? "自定义课程画像已保存，但还没有课程知识点，暂不能生成基于课程知识点的学习路径。"
                    : "没有可用于规划的已授权课程知识点");
        }
        var dependencies = new LinkedHashMap<String, Set<String>>();
        points.forEach(point -> dependencies.put(point, new LinkedHashSet<>()));
        var links = jdbc.queryForList("""
                SELECT knowledge_point_name, prerequisite_name FROM knowledge_prerequisite
                WHERE course_name = ? AND course_version = ? ORDER BY id
                """, course.courseName(), course.courseVersion());
        for (var link : links) {
            String target = (String) link.get("knowledge_point_name");
            String prerequisite = (String) link.get("prerequisite_name");
            if (!dependencies.containsKey(target) || !dependencies.containsKey(prerequisite)) {
                throw conflict("课程先修关系指向未授权或已删除的知识点");
            }
            dependencies.get(target).add(prerequisite);
        }
        return dependencies;
    }

    private List<String> orderedTopics(Map<String, Set<String>> dependencies, PlanPersonalization signals) {
        var ordered = new ArrayList<String>();
        var remaining = new LinkedHashSet<>(dependencies.keySet());
        Set<String> visited = new HashSet<>();
        Map<String, Integer> priority = new LinkedHashMap<>();
        for (String topic : dependencies.keySet()) {
            int weight = signals.priority(topic);
            if (weight > 0) propagatePriority(topic, weight, dependencies, priority);
        }
        while (!remaining.isEmpty()) {
            List<String> ready = remaining.stream().filter(point -> visited.containsAll(dependencies.get(point))).toList();
            if (ready.isEmpty()) {
                throw conflict("课程先修关系存在循环");
            }
            var next = ready.stream().filter(point -> priority.getOrDefault(point, 0) > 0)
                    .max(java.util.Comparator.comparingInt(point -> priority.getOrDefault(point, 0)));
            List<String> batch = next.isPresent() ? List.of(next.get()) : ready;
            ordered.addAll(batch);
            visited.addAll(batch);
            remaining.removeAll(batch);
        }
        return ordered;
    }

    private static void propagatePriority(String topic, int weight, Map<String, Set<String>> dependencies,
                                          Map<String, Integer> priority) {
        if (priority.getOrDefault(topic, 0) >= weight) return;
        priority.put(topic, weight);
        dependencies.get(topic).forEach(prerequisite -> propagatePriority(prerequisite, weight, dependencies, priority));
    }

    private String profileBaseline(String owner, Course course) {
        return Bm25CourseRetrieval.sha256(encode(List.of(owner, course)));
    }

    private Course profileCourse(Long id, String name) {
        if (id != null) return catalog.require(id);
        if (name == null || name.isBlank() || name.length() > 80) throw invalid("请先填写课程名称");
        // A learner's subject is profile data, never a public course or a retrieval source.
        return new Course(0, name.strip(), "user-reported");
    }

    /** Model advice is cached against the current learner and material context. */
    public void ensureCustomCourseOutline(String owner,String taskId) {
        if(modelConversation && taskId!=null) learningContext.ensure(owner,taskId);
    }
    public void ensureCustomCourseOutline(String owner,String taskId,Mode mode) {
        if(modelConversation && taskId!=null)learningContext.ensure(owner,taskId,mode==Mode.DAILY_PLAN || mode==Mode.FEEDBACK_ADJUSTMENT);
    }

    private String baseline(Context context, Mode mode, LocalDate today, String owner) {
        return Bm25CourseRetrieval.sha256(encode(List.of(context, mode,
                mode == Mode.FEEDBACK_ADJUSTMENT ? today.toString() : "",
                profileDetails.confirmed(owner,context.task().profileId()))));
    }

    private String encode(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot encode planning version", error);
        }
    }

    private static int days(LocalDate start, LocalDate end) {
        long count = ChronoUnit.DAYS.between(start, end) + 1;
        if (count < 1 || count > MAX_DAYS) {
            throw invalid("路径必须覆盖 1 至 90 天，且截止日期不可早于开始日期");
        }
        return (int) count;
    }

    private static String clip(String value, int size) {
        int length = value.codePointCount(0, value.length());
        return length <= size ? value : value.substring(0, value.offsetByCodePoints(0, size));
    }

    private static Draft draft(Mode mode, Long courseId, String taskId, String baseline, Map<String, Object> preview) {
        return new Draft(UUID.randomUUID().toString(), 1, baseline, mode, courseId, taskId, preview);
    }

    private static void assertBase(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw conflict("基础版本已有变化，请重新生成草稿");
        }
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.PARAMS_ERROR.getCode(), message);
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(409, message);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.NOT_FOUND_ERROR.getCode(), "没有可用于该操作的已确认阶段任务或课程");
    }

    private record StudyTask(String id, String profileId, String pathId, String goal, String foundation,
                             String profileUpdated, Long courseId, LocalDate deadline, int minutes, Integer weekendMinutes,
                             String slots, LocalDate startDate, LocalDate examDate, boolean weekdaysOnly) {
        int weekendLimit() { return StudyCalendar.weekendLimit(minutes, weekendMinutes, weekdaysOnly); }
    }

    private record TaskReference(String id, String profileId, String pathId) {
    }

    private record ProfileFields(String goal, String foundation, String updated, List<String> weakPoints, List<String> preferences, String courseName) {
    }

    private record ProfileSettings(Long courseId, LocalDate deadline, int minutes, Integer weekendMinutes) {
    }

    private record Path(String id, LocalDate start, LocalDate end, int version) {
    }

    private record Marker(String id, String clientKey, String type, String target, LocalDate date) {
    }

    private record Context(StudyTask task, Course course, List<String> topics, Path path, List<Marker> milestones,
                           List<DailyPlan> plans, Map<String, DailyPlanFeedback> feedback, PlanPersonalization personalization) {
    }
}
