package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog;
import com.a3.multi_agent_backend.agent.verification.QaCitationAccess;
import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.verification.VerifiedCourseQa;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.mapper.ChatArtifactMapper;
import com.a3.multi_agent_backend.model.dto.ChatSendDTO;
import com.a3.multi_agent_backend.model.entity.ChatArtifact;
import com.a3.multi_agent_backend.service.DailyPlanProtection;
import com.a3.multi_agent_backend.service.StageTaskService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import static com.a3.multi_agent_backend.agent.run.AgentRun.Mode;

@Service
public class NativeChatAgent {
    private static final String QUESTION = "native-chat:";
    private static final String WAITING = "native-wait:";
    private static final String BINDING = "_nativeChatRun";
    private static final long WAIT_NANOS = TimeUnit.SECONDS.toNanos(115);
    private static final String NUMBER = "([0-9]{1,3}|[零一二两三四五六七八九十百]{1,5})";
    private static final String TIME_UNIT = "(小时|分钟|分|min(?:ute)?s?\\b)";
    private static final Pattern MINUTES = Pattern.compile(NUMBER + "\\s*" + TIME_UNIT + "?", Pattern.CASE_INSENSITIVE);
    private static final Pattern FOUNDATION = Pattern.compile("零基础|有基础但一般|基础(?:很)?一般|有一定基础|入门|熟悉|熟练|基础扎实|初学");
    private static final Pattern GOAL = Pattern.compile("(?:目标(?:调整|修改|改|更新)?为|目标是|学习目标[：:])\\s*([^，。；]+)");
    private static final Pattern HISTORY = Pattern.compile("(?:学习经历(?:是|改为|[：:])|之前(?:学过|学到)|已经学过)\\s*([^，,。；;]+)");
    private static final Pattern SLOTS = Pattern.compile("(?:可用时段|可学习时段)(?:是|改为|[：:])\\s*([^，,。；;]+)");
    private static final Pattern STATED_GOAL = Pattern.compile("(?:^|[，,。；;：:\\n])\\s*(?:(?:我)?(?:想|打算|准备|要)\\s*)?((?:学习|复习|备考|自学)(?!时间|时段|计划|路径|画像|目标|路线|经历|历史|资源|资料)[^，,。；;：:\\n]{1,220})");
    private static final Pattern DAILY_MINUTES = hoursAfter("每天|每日|工作日");
    private static final Pattern WORKDAY_MINUTES = hoursAfter("工作日");
    private static final Pattern WEEKEND_MINUTES = hoursAfter("周末|休息日");
    private static final Pattern PROFILE_TIME = Pattern.compile("(每天|每日|一天|工作日|周末|休息日)"
            + "[^0-9零一二两三四五六七八九十百，,。；;]{0,8}" + NUMBER + "\\s*" + TIME_UNIT, Pattern.CASE_INSENSITIVE);
    private static final Pattern SOLE_STUDY = Pattern.compile("^(?:我)?(?:想|打算|准备|要)(?:学习|复习|备考|自学)");
    private static final Pattern PAUSE = Pattern.compile("(?m)(?:^|[，,。；;！!\\n])\\s*(?:请|先|暂且)?(?:别|不要|暂不|暂停|暂缓)(?:[这本]次|当前)?(?:继续)?(?:生成|创建|构建|安排|更新|执行)?(?:这次|当前|本次|这个|那个)?(?:学习画像|画像|学习路径|每日计划|计划|任务|待办)?(?:了|吧)?\\s*(?=$|[，,。；;！!\\n])");
    private static final String DAILY_OP = "(?:重新)?(?:生成|构建|创建|制定|安排|更新|调整|重做)";
    private static final String DAILY_DEFER = "(?:我\\s*)?(?:(?:请|可以|能否|先|暂时|现在)\\s*){0,3}"
            + "(?:别|不要|不用|不必|不需要|不想|暂不|暂停|暂缓|不)\\s*(?:再|继续)?\\s*";
    private static final Pattern DAILY_PAUSE = Pattern.compile("(?:^|[，,。；;！!\\n])\\s*(?:"
            + "每日计划\\s*" + DAILY_DEFER + DAILY_OP + "|" + DAILY_DEFER + DAILY_OP + "\\s*(?:现有的|原来的)?每日计划)"
            + "(?:了|吧|吗)?\\s*(?=$|[，,。；;！!？?\\n])");
    private static final Pattern DAILY_VIEW = Pattern.compile(
            "(?:查看|回看|看看|看一下|浏览|看)\\s*(?:一下|现有的?|已有的?|当前的?|原来的?|原有的?|之前的?|以前的?|已确认的?){0,2}(?:每日计划|原计划)"
                    + "|每日计划\\s*(?:在哪|怎么看|如何查看|能看看吗)");
    private static final Pattern PLANNING_VIEW = Pattern.compile(
            "(?:查看|回看|看看|看一下|浏览|(?<=只想)看|(?<=只)看)\\s*(?:一下|现有的?|已有的?|当前的?|原来的?|之前的?|旧的?){0,2}"
                    + "(?:学习画像|画像|学习路径|学习路线|路径|阶段任务)"
                    + "|(?:画像|学习路径|学习路线|阶段任务)\\s*(?:在哪|怎么看|如何查看|能看看吗)");
    private static final String DIRECTIVE = "(?:^|[，,。；;！!\\n])\\s*(?:请|先|暂时|现在|我\\s*){0,3}"
            + "(?:(?:学习画像|画像|学习路径|每日计划|当前任务)\\s*)?";
    private static final String NEGATION = "(?:别|不要|不用|不必|无需|不需要|不想|暂不|不打算|不)\\s*(?:帮我|给我)?\\s*(?:再|继续|重新)?\\s*";
    private static final Pattern NEGATED_CONTROL = Pattern.compile(DIRECTIVE + NEGATION + "(?:取消|终止|结束|放弃|暂停|恢复)");
    private static final Pattern NEGATED_CHANGE = Pattern.compile(DIRECTIVE + NEGATION
            + "(?:生成|创建|构建|建立|制定|安排|更新|调整|修改|重做|导入|提交|确认)");
    private static final String DEADLINE_LABEL = "(?:学习截止日期|截止日期|截止日|期限|学完时间)";
    private static final Pattern DEADLINE_EDIT = Pattern.compile(DIRECTIVE + "(?:把)?" + DEADLINE_LABEL
            + "\\s*(?:调整|修改|改|设|更新)(?:为|到|成|至)?");
    private static final Pattern DEADLINE_HOLD = Pattern.compile(DIRECTIVE + "(?:(?:把)?" + DEADLINE_LABEL
            + "\\s*" + NEGATION + "(?:改|动|调整|修改|更新)|" + NEGATION + "(?:改|调整|修改|更新)\\s*" + DEADLINE_LABEL + ")");
    private static final Pattern UNCLEAR_TASK = Pattern.compile("另一个|那个|上一个|前一个|之前的|所有|全部");
    private static final Pattern CANCEL = Pattern.compile("^(?:请)?(?:算了|不做了|不用了|(?:取消|结束|放弃)(?:这次|本次|当前|这个|那个|另一个|上一个|前一个|之前的|所有)?(?:任务|待办|学习画像|画像|学习路径|路径|每日计划|课程答疑|计划)?(?:吧|了)?)[。！!？?]*$");
    private static final Pattern UNCLEAR_CANCEL = Pattern.compile("^(?:请|帮我|麻烦)?(?:取消|终止|放弃|算了|不用了|不做了)");
    private static final Pattern CONTINUE = Pattern.compile("^(?:请)?(?:继续|恢复)(?:生成|执行|刚才的任务|当前任务)?(?:吧)?[。！!]*$");
    private static final Pattern KEEP_WEEKEND = Pattern.compile("(?:周末|休息日)[^，,。；;]{0,8}(?:照旧|保持|不变|别动|不要改|不用改)");
    private static final Pattern FUTURE_TIME_CHANGE = Pattern.compile("(?:后面|后续|未来|接下来|从明天|未开始).*?(?:工作日|每天|每日|周末).*?(?:改到|改为|改成|减到|调到|上限|最多|缩短|增加)");
    private static final Pattern QA_ASIDE = Pattern.compile("^(?:我)?(?:能不能|想|先|顺便|另外){0,3}"
            + "(?:(?:插|问)(?:一个|个)?问题|问一下|做课程答疑)(?=$|[，,。；;：:？！!?\\s])");

    private final AgentRunStore store;
    private final PublicCourseCatalog courses;
    private final StageTaskService tasks;
    private final NativeStudyPlanner planner;
    private final ObjectMapper json;
    private final ChatArtifactMapper artifacts;
    private final QaCitationAccess citationAccess;
    @org.springframework.beans.factory.annotation.Autowired
    private StarConversationAgent conversation;
    @org.springframework.beans.factory.annotation.Value("${agent.conversation.model-enabled:true}")
    private boolean modelConversation = true;

    public NativeChatAgent(AgentRunStore store, PublicCourseCatalog courses, StageTaskService tasks,
                           NativeStudyPlanner planner, ObjectMapper json, ChatArtifactMapper artifacts,
                           QaCitationAccess citationAccess) {
        this.store = store;
        this.courses = courses;
        this.tasks = tasks;
        this.planner = planner;
        this.json = json;
        this.artifacts = artifacts;
        this.citationAccess = citationAccess;
    }

    public Turn reply(String owner, String session, String messageId, ChatSendDTO request, String text,
                      BooleanSupplier cancelled, Consumer<VerifiedCourseQa.Stage> progress, Consumer<AgentRun.View> activeRun) {
        try {
            return routeReply(owner, session, messageId, request, text, cancelled, progress, activeRun);
        } catch (ProfileMessage.InvalidPreferences | ProfileConflict | ChatPlanningDate.Invalid invalid) {
            return keepPendingQuestion(owner, session, invalid.getMessage());
        }
    }

    private Turn routeReply(String owner, String session, String messageId, ChatSendDTO request, String text,
                            BooleanSupplier cancelled, Consumer<VerifiedCourseQa.Stage> progress, Consumer<AgentRun.View> activeRun) {
        if (isPlanningView(text)) return planningView(owner, session, text);
        if (DEADLINE_HOLD.matcher(text).find()) return keepPendingQuestion(owner, session, "已保留原截止日期。");
        if (NEGATED_CONTROL.matcher(text).find()) return keepPendingQuestion(owner, session, "已保留当前待办状态。");
        var control = control(text);
        if (control != null && !(control == Control.CONTINUE && request.getEventId() != null
                && request.getEventId().startsWith(WAITING))) {
            return handleControl(owner, session, messageId, request, text, control, cancelled, progress, activeRun);
        }
        if (NEGATED_CHANGE.matcher(text).find()) return keepPendingQuestion(owner, session, "已保留当前状态。需要处理时，请说明要继续的任务。");
        if (request.getSourceArtifactId() != null && !request.getSourceArtifactId().isBlank()) {
            var artifact = artifacts.selectOne(new LambdaQueryWrapper<ChatArtifact>()
                    .eq(ChatArtifact::getArtifactId, request.getSourceArtifactId())
                    .eq(ChatArtifact::getUserId, owner).eq(ChatArtifact::getSessionId, session)
                    .eq(ChatArtifact::getArtifactType, "profile").eq(ChatArtifact::getStatus, "draft"));
            if (artifact == null) throw new BusinessException(404, "画像草稿不存在");
            Binding binding;
            try {
                binding = json.convertValue(json.readTree(artifact.getPayloadJson()).path(BINDING), Binding.class);
            } catch (com.fasterxml.jackson.core.JsonProcessingException | IllegalArgumentException invalid) {
                throw new BusinessException(409, "请重新生成这份画像草稿");
            }
            if (binding == null || binding.confirm() == null) throw new BusinessException(409, "请重新生成这份画像草稿");
            var previous = store.chatState(owner, session, binding.runId());
            var changes = planningWithPreferences(request, previous.mode(), text, List.of(), previous.taskId(),
                    previous.planning().preferences());
            if(modelConversation) changes=changes.merge(conversation.initialProfile(text));
            if (invalidProfileDate(changes, text)) return new Turn(message("请填写有效的学习截止日期，原草稿已保留。"), null, null);
            var run = store.reviseChatProfile(owner, session, binding.runId(), binding.confirm(), changes, messageId);
            return present(owner, session, await(owner, run.runId(), cancelled, progress, activeRun));
        }
        String event = request.getEventId();
        String active = store.chatActiveRun(owner, session);
        Mode mode = incomingMode(request.getMode(), text);
        if (modelConversation && event == null && active == null
                && (request.getMode() == null || request.getMode().isBlank() || request.getMode().equals("auto"))) {
            mode = conversation.intent(text);
            if (mode == Mode.LEARNING_QA && courseId(request,text,mode)==null) mode=Mode.CHAT;
        }
        if (!Boolean.TRUE.equals(request.getStartOperation())) {
            String arithmetic = ChatArithmetic.answer(text);
            if (arithmetic != null) {
                if (active != null && ChatPlanningDate.incompleteCalendar(text)) {
                    var waiting = store.get(owner, active).nextAction();
                    if (waiting != null && expectsDate(waiting.fields())) ChatPlanningDate.deadline(text, true);
                }
                return keepPendingQuestion(owner, session, arithmetic);
            }
            boolean clearQuestion = route(text) == Mode.LEARNING_QA && !qaLabelOnly(text)
                    || isFollowUp(text) && store.hasRecentChatAnswer(owner, session);
            if (clearQuestion && active != null && (event == null || !event.startsWith(WAITING))) {
                var current = store.get(owner, active);
                var state = store.chatState(owner, session, active);
                if (state.mode() != Mode.LEARNING_QA && (current.status() == AgentRun.Status.WAITING_INPUT
                        || current.status() == AgentRun.Status.WAITING_CONFIRMATION)) {
                    Long course = courseId(request, text, Mode.LEARNING_QA);
                    if (course == null && state.courseId() != null) course = courses.require(state.courseId()).id();
                    if (course == null) return keepPendingQuestion(owner, session, "请在问题里补充课程名称。已保留当前待办。");
                    var aside = store.createChat(owner, new AgentRun.Create("chat:aside:" + messageId, session, text,
                            course, Mode.LEARNING_QA, null, null), false, null);
                    return present(owner, session, await(owner, aside.runId(), cancelled, progress, activeRun));
                }
            }
            if (clearQuestion && active == null) {
                mode = Mode.LEARNING_QA;
                if (event != null && event.startsWith(QUESTION)) event = null;
            }
        }
        if (event == null && active != null && mode != Mode.AUTO && mode != Mode.CHAT) {
            var existing = store.get(owner, active);
            var state = store.chatState(owner, session, active);
            if (!state.paused() && existing.nextAction() != null) {
                var fields = existing.nextAction().fields();
                boolean choseLegacyMode = state.mode() == Mode.AUTO && fields.contains("mode");
                boolean choseTask = state.mode() == mode && fields.contains("targetTaskId")
                        && Boolean.TRUE.equals(request.getStartOperation()) && request.getTargetTaskId() != null
                        && !request.getTargetTaskId().isBlank();
                if (choseLegacyMode || choseTask) event = QUESTION + existing.nextAction().questionId();
            }
        }
        if (event == null && active != null && ChatPlanningDate.mentions(text)) {
            var existing = store.get(owner, active);
            var state = store.chatState(owner, session, active);
            if (!state.paused() && existing.nextAction() != null && expectsDate(existing.nextAction().fields())) {
                event = QUESTION + existing.nextAction().questionId();
            }
        }
        if (event != null && event.startsWith(WAITING)) {
            String id = event.substring(WAITING.length());
            store.chatState(owner, session, id);
            return present(owner, session, await(owner, id, cancelled, progress, activeRun));
        }
        if (event != null && event.startsWith(QUESTION)) {
            String id = store.chatQuestionRun(owner, session, event.substring(QUESTION.length()));
            var current = store.get(owner, id);
            var previous = store.chatState(owner, session, id);
            if (previous.paused()) return present(owner, session, current);
            if (isProfile(previous.mode()) && isQaAside(text) && !current.nextAction().fields().contains("profileDetail")) return profileQaAside(current, previous);
            Mode selected = previous.mode() == Mode.AUTO ? route(text) : previous.mode();
            var fields = current.nextAction().fields();
            // Old checkpoints may ask for course and goal together. Resolve the course first.
            if (selected == Mode.PROFILE && previous.courseId() == null && previous.planning().courseName() == null) {
                fields = List.of("courseId");
            }
            if (selected == Mode.PROFILE && !fields.contains("courseId")) {
                String knownCourse = previous.courseId() == null ? previous.planning().courseName()
                        : courses.require(previous.courseId()).courseName();
                if (knownCourse != null && knownCourse.equals(text.strip())) {
                    return waiting(current, previous, "课程「" + knownCourse + "」已经记录。\n" + question(fields, selected));
                }
            }
            String newTask = fields.contains("targetTaskId") || fields.contains("mode")
                    ? taskId(request, text, selected) : null;
            // Typed controls bypass every natural-language date/time extractor, including display labels.
            var changes = selected==Mode.PROFILE && request.getPlanningInput()!=null
                    ? new AgentRun.Planning(null,null,null,null,null,null,null,null)
                    : planningWithPreferences(request, selected, text, fields,
                        newTask == null ? previous.taskId() : newTask, previous.planning().preferences());
            if (selected == Mode.PROFILE && fields.contains("profileDetail")) {
                changes=modelConversation ? conversation.answerDetail(text,previous.planning())
                        : previous.planning().withDiscovery(previous.planning().discovery().answer(text));
                if(changes==null)return waiting(current,previous,"这条信息还不够明确，可以再说明一下，或跳过这题。\n"
                        + previous.planning().discovery().next().question());
            } else if (selected == Mode.PROFILE && request.getPlanningInput() != null) {
                var typed=request.getPlanningInput();
                changes=new AgentRun.Planning(null,null, fields.contains("deadline") ? typed.deadline():null,
                        fields.contains("dailyMinutes") ? typed.dailyMinutes():null,
                        fields.contains("deadline") ? typed.startDate():null,
                        fields.contains("weekendMinutes") ? typed.weekendMinutes():null,null,null);
                LocalDate periodStart=changes.startDate()==null ? DailyPlanProtection.today() : changes.startDate();
                if (changes.deadline()!=null && (periodStart.isBefore(DailyPlanProtection.today())
                        || changes.deadline().isBefore(periodStart)
                        || java.time.temporal.ChronoUnit.DAYS.between(periodStart,changes.deadline())>89))
                    throw new BusinessException(400,"请选择从今天起、最长90天的有效学习周期");
            } else if (modelConversation && selected == Mode.PROFILE && fields.size()==1
                    && List.of("goal","foundation","weakPoints","preferences","availableSlots","learningHistory").contains(fields.get(0))) {
                changes=conversation.collect(text,fields.get(0),previous.planning());
                if (changes==null) return waiting(current,previous,"我还没理解这项信息，能再说明一下吗？\n"+question(fields,selected));
            } else if (!modelConversation && selected==Mode.PROFILE && fields.size()==1) {
                String field=fields.get(0);
                var list=text.matches(".*(?:不确定|不知道|没有|跳过).*") ? List.<String>of() : List.of(text);
                if (List.of("weakPoints","preferences","availableSlots","learningHistory").contains(field))
                    changes=new AgentRun.Planning(null,null,null,null,null,null,
                            field.equals("weakPoints")?list:null,field.equals("preferences")?list:null,null,
                            field.equals("learningHistory")?text:null,field.equals("availableSlots")?text:null);
            }
            Long selectedCourse = fields.contains("courseId") || fields.contains("mode") ? courseId(request, text, selected) : null;
            if (selected == Mode.PROFILE && fields.contains("courseId") && selectedCourse == null) {
                String name = customCourseName(text);
                if (name == null) return waiting(current, previous, "请先只回复课程名称，例如「计量经济学」。目标、基础和时间可以接着填写。");
                changes = changes.withCourseName(name);
            }
            if (selected == Mode.PROFILE && fields.contains("courseId") && selectedCourse != null) {
                changes = changes.withCourseName(courses.require(selectedCourse).courseName());
            }
            var merged = previous.planning().merge(changes);
            if(selected==Mode.PROFILE && modelConversation) {
                merged=reviewProfile(merged);
                changes=merged;
            }
            var feedback = feedbackInput(owner, newTask == null ? previous.taskId() : newTask, selected,
                    merged, keepScheduledWeekends(text)
                            || "weekendMinutes".equals(previous.chatField()) && changes != null && changes.weekendMinutes() == null);
            var input = new AgentRun.Input(current.nextAction().questionId(), current.version(),
                    selectedCourse,
                    selected == Mode.FEEDBACK_ADJUSTMENT ? feedback.planning() : changes,
                    selected == previous.mode() ? null : selected, newTask);
            try {
                String field = feedback.field() == null ? missingProfileWeekend(selected, merged, text) : feedback.field();
                var resumed = store.resumeChat(owner, id, input, field, messageId);
                return present(owner, session, resumable(resumed) ? await(owner, id, cancelled, progress, activeRun) : resumed);
            } catch (BusinessException failure) {
                if (failure.getCode() != 400) throw failure;
                return present(owner, session, current);
            }
        }
        if (event != null && !event.isBlank()) {
            return new Turn(message("这条追问属于旧会话流程。请在当前对话重新描述你想完成的学习任务。"), null, null);
        }

        // Small talk should not discard the learner's pending planning work.
        if (mode == Mode.CHAT) {
            return new Turn(message(modelConversation ? conversation.chat(owner,session,text,active==null ? "无": "保留当前待办")
                    : AgentGuidance.reply(text).get("answer").toString()), null, null);
        }
        if (active != null) {
            var existing = store.get(owner, active);
            if (existing.status() == AgentRun.Status.WAITING_INPUT && isQaAside(text)) {
                var state = store.chatState(owner, session, active);
                if (isProfile(state.mode()) && !state.paused()) return profileQaAside(existing, state);
            }
            if (existing.status() == AgentRun.Status.WAITING_CONFIRMATION
                    && (isProfileTimeCorrection(text) || asksToEditDeadline(text) || ProfileMessage.mentionsResourcePreference(text)
                    || HISTORY.matcher(text).find() || SLOTS.matcher(text).find())) {
                var state = store.chatState(owner, session, active);
                if (isProfile(state.mode())) {
                    var changes = planningWithPreferences(request, state.mode(), text, List.of(), state.taskId(),
                            state.planning().preferences());
                    if (invalidProfileDate(changes, text)) return new Turn(message("请填写有效的学习截止日期，原草稿已保留。"), null, null);
                    if (changes.deadline() != null || changes.dailyMinutes() != null || changes.weekendMinutes() != null
                            || changes.preferences() != null || changes.learningHistory() != null || changes.availableSlots() != null) {
                        var draft = json.convertValue(existing.result().path("draft"), AgentRun.Draft.class);
                        var revision = new AgentRun.Confirm(draft.draftId(), draft.draftVersion(), draft.baseVersion());
                        var revised = store.reviseChatProfile(owner, session, active, revision, changes, messageId);
                        return present(owner, session, await(owner, revised.runId(), cancelled, progress, activeRun));
                    }
                }
            }
            if (existing.status() == AgentRun.Status.WAITING_INPUT && existing.nextAction() != null) {
                var state = store.chatState(owner, session, active);
                return waiting(existing, state, "已保留当前待办。可以继续回答上一轮、回复「取消当前任务」，或从历史会话开启新对话。\n"
                        + question(existing.nextAction().fields(), state.mode()));
            }
            return new Turn(message(existing.status() == AgentRun.Status.WAITING_CONFIRMATION
                    ? "这次对话还有待确认的草稿。请在卡片上确认，回复「取消当前任务」，或开启新对话。"
                    : "这次对话还有正在处理的任务。可以回复「继续」查看结果，或开启新对话。"), null, null);
        }
        if (mode == Mode.AUTO) {
            return new Turn(message(modelConversation ? conversation.chat(owner,session,text,"无") : question(List.of("mode"), Mode.AUTO)), null, null);
        }
        String task = taskId(request, text, mode);
        var supplied = planningWithPreferences(request, mode, text, List.of(), task, null);
        if(modelConversation && mode==Mode.PROFILE && !Boolean.TRUE.equals(request.getStartOperation())) {
            supplied=supplied.merge(conversation.initialProfile(text));
        }
        var feedback = feedbackInput(owner, task, mode, supplied, keepScheduledWeekends(text));
        String field = feedback.field();
        if (field == null && mode == Mode.FEEDBACK_ADJUSTMENT && Boolean.TRUE.equals(request.getStartOperation())
                && !Boolean.TRUE.equals(request.getAutoAdjust()) && supplied.dailyMinutes() == null
                && supplied.weekendMinutes() == null && supplied.deadline() == null) {
            field = "feedbackChange";
        }
        if (field == null) field = missingProfileWeekend(mode, supplied, text);
        Long initialCourse=courseId(request,text,mode);
        if(initialCourse==null && mode==Mode.PROFILE && supplied.courseName()!=null)
            initialCourse=courseId(request,supplied.courseName(),mode);
        var initialPlanning=feedback.planning();
        if (mode==Mode.PROFILE && initialCourse!=null) initialPlanning=initialPlanning.withCourseName(courses.require(initialCourse).courseName());
        if(mode==Mode.PROFILE && modelConversation) initialPlanning=reviewProfile(initialPlanning);
        var run = store.createChat(owner, new AgentRun.Create("chat:" + messageId, session, text,
                initialCourse, mode, task, initialPlanning), false, field);
        return present(owner, session, resumable(run) ? await(owner, run.runId(), cancelled, progress, activeRun) : run);
    }

    public static boolean isChatControl(String text) {
        return control(text) != null || NEGATED_CONTROL.matcher(text).find() || NEGATED_CHANGE.matcher(text).find()
                || DEADLINE_HOLD.matcher(text).find();
    }

    public static boolean isPlanningView(String text) {
        return DAILY_VIEW.matcher(text).find() || PLANNING_VIEW.matcher(text).find();
    }

    public static boolean permitsWithoutModel(ChatSendDTO request, String text) {
        if (Boolean.TRUE.equals(request.getStartOperation()) || request.getSourceArtifactId() != null) return false;
        if (isPlanningView(text) || NEGATED_CONTROL.matcher(text).find() || NEGATED_CHANGE.matcher(text).find()
                || DEADLINE_HOLD.matcher(text).find()) return true;
        Control command = control(text);
        return command == Control.CANCEL || command == Control.PAUSE
                || command == Control.CONTINUE && request.getEventId() != null && request.getEventId().startsWith(WAITING);
    }

    private static Control control(String text) {
        if (CANCEL.matcher(text.strip()).matches() || UNCLEAR_CANCEL.matcher(text.strip()).find()) return Control.CANCEL;
        if (PAUSE.matcher(text).find() || DAILY_PAUSE.matcher(text).find()) return Control.PAUSE;
        if (CONTINUE.matcher(text.strip()).matches()) return Control.CONTINUE;
        return null;
    }

    private Turn planningView(String owner, String session, String text) {
        String content = DAILY_VIEW.matcher(text).find()
                ? "可以在「我的画像」打开对应的学习任务，查看已确认的每日计划。你想查看哪项学习任务？"
                : "可以在「我的画像」查看已确认的画像和学习路径，也可以从历史会话查看已有的草稿卡片。";
        return keepPendingQuestion(owner, session, content);
    }

    private Turn keepPendingQuestion(String owner, String session, String content) {
        String active = store.chatActiveRun(owner, session);
        if (active != null) {
            var run = store.get(owner, active);
            if (run.status() == AgentRun.Status.WAITING_INPUT && run.nextAction() != null) {
                var state = store.chatState(owner, session, active);
                if (state.mode() != Mode.AUTO) return waiting(run, state, content);
            }
        }
        return new Turn(message(content), null, null);
    }

    public Map<String, String> pendingContext(String owner, String session) {
        String active = store.chatActiveRun(owner, session);
        if (active == null) return Map.of();
        var view = store.get(owner, active);
        var state = store.chatState(owner, session, active);
        if (view.nextAction() != null) {
            var context=new LinkedHashMap<String,String>();
            context.put("eventId",QUESTION+view.nextAction().questionId());
            context.put("mode",chatMode(state.mode()));
            context.put("field",view.nextAction().fields().isEmpty()?"":view.nextAction().fields().get(0));
            if(state.mode()==Mode.PROFILE) {
                String course=state.courseId()==null ? state.planning().courseName():courses.require(state.courseId()).courseName();
                var related=tasks.listTasks("profile_update").stream().filter(task->course!=null && course.equals(task.get("courseName"))).toList();
                if(!related.isEmpty()) context.put("relatedTasks",json.valueToTree(related).toString());
            }
            return context;
        }
        if(state.mode()==Mode.PROFILE && view.status()==AgentRun.Status.WAITING_CONFIRMATION) {
            String course=state.courseId()==null ? state.planning().courseName():courses.require(state.courseId()).courseName();
            var related=tasks.listTasks("profile_update").stream().filter(task->course!=null && course.equals(task.get("courseName"))).toList();
            if(!related.isEmpty()) return Map.of("relatedTasks",json.valueToTree(related).toString());
        }
        return resumable(view) ? Map.of("eventId", WAITING + active, "mode", chatMode(state.mode())) : Map.of();
    }

    private Turn handleControl(String owner, String session, String messageId, ChatSendDTO request, String text,
                               Control control, BooleanSupplier cancelled, Consumer<VerifiedCourseQa.Stage> progress, Consumer<AgentRun.View> activeRun) {
        String id = store.chatActiveRun(owner, session);
        if (id == null) {
            if (control == Control.PAUSE) {
                String input = withoutPause(text);
                Mode mode = incomingMode(request.getMode(), input);
                if (mode != Mode.AUTO && mode != Mode.CHAT && !input.isBlank()) {
                    String task = taskId(request, input, mode);
                    return present(owner, session, store.createChat(owner, new AgentRun.Create("chat:" + messageId, session,
                            input, courseId(request, input, mode), mode, task,
                            planningWithPreferences(request, mode, input, List.of(), task, null)), true, null));
                }
            }
            return new Turn(message(control == Control.CANCEL ? "你想取消哪项待办？请说明任务名称。"
                    : "这次对话没有可暂停或恢复的待办。请告诉我你要处理哪项任务。"), null, null);
        }
        var state = store.chatState(owner, session, id);
        var view = store.get(owner, id);
        boolean unclearCancellation = control == Control.CANCEL && !CANCEL.matcher(text.strip()).matches();
        if (unclearCancellation || (Boolean.TRUE.equals(request.getStartOperation())
                && request.getTargetTaskId() != null && !request.getTargetTaskId().isBlank()
                && !request.getTargetTaskId().equals(state.taskId()))
                || !matchesControlTarget(text, state.mode(), request.getEventId(), view)) {
            if (view.nextAction() != null) {
                return waiting(view, state, "你指的是这次对话的哪项待办？请说明任务名称。");
            }
            return new Turn(message("你想处理哪项待办？请说明任务名称。"), null, null);
        }
        return switch (control) {
            case PAUSE -> present(owner, session, store.pauseChat(owner, session, id,
                    planningWithPreferences(request, state.mode(), withoutPause(text), List.of(), state.taskId(),
                            state.planning().preferences()), messageId));
            case CANCEL -> {
                var ended = store.cancelChat(owner, session, id);
                if (ended.status() == AgentRun.Status.CANCELLED && state.mode() == Mode.LEARNING_QA) yield present(owner, session, ended);
                yield new Turn(message(ended.status() == AgentRun.Status.CANCELLED
                        ? "已取消当前待办。你可以在这次对话发起新任务。" : "当前任务已经结束。"), null, null);
            }
            case CONTINUE -> {
                var continued = store.continueChat(owner, session, id, messageId);
                yield present(owner, session, resumable(continued) ? await(owner, id, cancelled, progress, activeRun) : continued);
            }
        };
    }

    private static String withoutPause(String text) {
        return PAUSE.matcher(DAILY_PAUSE.matcher(text).replaceAll("")).replaceAll("")
                .replaceFirst("^[\\p{P}\\s]+$", "").strip();
    }

    private static boolean matchesControlTarget(String text, Mode mode, String event, AgentRun.View current) {
        if (event != null && event.startsWith(QUESTION)
                && (current.nextAction() == null || !event.equals(QUESTION + current.nextAction().questionId()))) return false;
        if (event != null && event.startsWith(WAITING) && !event.equals(WAITING + current.runId())) return false;
        if (UNCLEAR_TASK.matcher(text).find() || text.matches(".*[？?]$")) return false;
        String target = DAILY_PAUSE.matcher(text).find() ? "每日计划" : text;
        var pause = PAUSE.matcher(text);
        if (pause.find()) target = pause.group();
        if (target.contains("画像")) {
            return mode == Mode.PROFILE || mode == Mode.PROFILE_UPDATE;
        }
        if (target.contains("路径")) {
            return mode == Mode.LEARNING_PATH || mode == Mode.PATH_UPDATE;
        }
        if (target.contains("每日计划")) {
            return mode == Mode.DAILY_PLAN || mode == Mode.FEEDBACK_ADJUSTMENT;
        }
        return !target.contains("课程答疑") || mode == Mode.LEARNING_QA;
    }

    public boolean hasDraft(Map<String, Object> payload) {
        return payload.containsKey(BINDING);
    }

    public boolean currentDraft(String owner, String session, Map<String, Object> payload) {
        Binding binding = json.convertValue(payload.get(BINDING), Binding.class);
        var run = store.get(owner, binding.runId());
        return session.equals(run.sessionId()) && run.status() == AgentRun.Status.WAITING_CONFIRMATION
                && binding.confirm().draftId().equals(run.result().at("/draft/draftId").asText());
    }

    public Map<String, Object> confirm(String owner, String session, Map<String, Object> payload) {
        Binding binding = json.convertValue(payload.get(BINDING), Binding.class);
        store.chatState(owner, session, binding.runId());
        var confirmed = store.confirm(owner, binding.runId(), binding.confirm(), planner::confirm);
        if (confirmed.status() != AgentRun.Status.SUCCEEDED) {
            throw new BusinessException(409, "草稿已过期，请重新生成");
        }
        return asMap(confirmed.result().path("committed"));
    }

    private AgentRun.View await(String owner, String id, BooleanSupplier cancelled, Consumer<VerifiedCourseQa.Stage> progress, Consumer<AgentRun.View> activeRun) {
        long started = System.nanoTime();
        long cursor = 0;
        boolean first = true;
        while (true) {
            var run = store.get(owner, id);
            if (first && resumable(run)) activeRun.accept(run);
            first = false;
            for (var event : store.events(owner, id, cursor)) {
                cursor = event.eventSeq();
                if ("step.started".equals(event.type())) {
                    String stage = event.payload().path("stage").asText();
                    for (var known : VerifiedCourseQa.Stage.values()) {
                        if (known.name().equals(stage)) progress.accept(known);
                    }
                }
            }
            if (!resumable(run) || cancelled.getAsBoolean() || System.nanoTime() - started >= WAIT_NANOS) return run;
            try {
                Thread.sleep(150);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return run;
            }
        }
    }

    private AgentRun.Planning reviewProfile(AgentRun.Planning planning) {
        if((planning.discovery()==null || !planning.discovery().reviewed()) && planning.goal()!=null && !planning.goal().isBlank()
                && planning.foundation()!=null && !planning.foundation().isBlank()
                && planning.deadline()!=null && planning.dailyMinutes()!=null && planning.courseName()!=null)
            return planning.withDiscovery(conversation.reviewProfile(planning));
        return planning;
    }

    private Turn present(String owner, String session, AgentRun.View run) {
        var state = store.chatState(owner, session, run.runId());
        String mode = chatMode(state.mode());
        if (run.nextAction() != null) {
            return waiting(run, state, state.paused() ? "已暂停当前任务，已提供的信息会保留。回复「继续」可以接着办理。"
                    : modelConversation && state.mode()==Mode.PROFILE && run.nextAction().fields().size()==1
                        ? conversation.question(run.nextAction().fields().get(0),state.planning(),question(run.nextAction().fields(),state.mode()))
                        : question(run.nextAction().fields(), state.mode()));
        }
        if (run.status() == AgentRun.Status.WAITING_CONFIRMATION) {
            var draft = json.convertValue(run.result().path("draft"), AgentRun.Draft.class);
            var payload = new LinkedHashMap<>(draft.preview());
            String type = switch (draft.mode()) {
                case PROFILE, PROFILE_UPDATE -> "profile";
                case LEARNING_PATH, PATH_UPDATE -> "path";
                default -> "daily_plan";
            };
            payload.put("artifactType", type);
            payload.put("mode", mode);
            payload.put(BINDING, new Binding(run.runId(), new AgentRun.Confirm(draft.draftId(), draft.draftVersion(), draft.baseVersion())));
            boolean update = draft.mode() == Mode.FEEDBACK_ADJUSTMENT || draft.mode() == Mode.PROFILE_UPDATE
                    || draft.mode() == Mode.PATH_UPDATE;
            return new Turn(payload, update ? "update" : "build", draft.taskId());
        }
        if (resumable(run)) {
            return new Turn(Map.of("needReply", true, "eventId", WAITING + run.runId(),
                    "question", "任务还在处理，可以回复「继续」查看结果。", "mode", mode), null, state.taskId());
        }
        JsonNode value = citationAccess.visibleRun(owner, run.result());
        if (value != null && value.hasNonNull("answer")) {
            var payload = new LinkedHashMap<>(message(value.path("answer").asText()));
            payload.put("mode", mode);
            if (value.has("citations")) payload.put("citations", json.convertValue(value.get("citations"), List.class));
            if (value.has("trust")) payload.put("trust", asMap(value.get("trust")));
            if (value.has("answerStatus")) payload.put("qaMessageId", run.runId().replace("-", ""));
            return new Turn(payload, null, state.taskId());
        }
        var failure = new LinkedHashMap<>(message(value == null ? "任务未完成，请重新发起。"
                : value.path("message").asText("任务未完成，请重新发起。")));
        if (state.mode() == Mode.LEARNING_QA) failure.put("mode", mode);
        return new Turn(failure, null, state.taskId());
    }

    private Turn waiting(AgentRun.View run, AgentRunStore.State state, String text) {
        return new Turn(Map.of("needReply", true, "eventId", QUESTION + run.nextAction().questionId(),
                "question", text, "mode", chatMode(state.mode())), null, state.taskId());
    }

    private static boolean isQaAside(String text) {
        return !ProfileMessage.mentionsResourcePreference(text)
                && (QA_ASIDE.matcher(text.strip()).find() || route(text) == Mode.LEARNING_QA);
    }

    private Turn profileQaAside(AgentRun.View run, AgentRunStore.State state) {
        return waiting(run, state, "画像已填写的信息会保留。要先做课程答疑，可以打开左上角「历史会话」，点「开启新对话」，再从「+」翻到下一页选择「课程资料答疑」。"
                + "答疑后从历史会话返回这里即可继续。\n" + question(run.nextAction().fields(), state.mode()));
    }

    private enum Control { PAUSE, CANCEL, CONTINUE }

    private static boolean isProfile(Mode mode) {
        return mode == Mode.PROFILE || mode == Mode.PROFILE_UPDATE;
    }

    private static boolean isProfileTimeCorrection(String text) {
        return PROFILE_TIME.matcher(text).find() && !text.matches(".*[？?]$");
    }

    private static boolean asksToEditDeadline(String text) {
        return DEADLINE_EDIT.matcher(text).find() || ChatPlanningDate.bareCalendar(text);
    }

    private static boolean expectsDate(List<String> fields) {
        return fields.contains("deadline") || fields.contains("pathChange") || fields.contains("feedbackChange");
    }

    private static boolean invalidProfileDate(AgentRun.Planning changes, String text) {
        return changes.deadline() == null ? asksToEditDeadline(text) : changes.deadline().isBefore(DailyPlanProtection.today());
    }

    private static boolean keepScheduledWeekends(String text) {
        return KEEP_WEEKEND.matcher(text).find()
                || WORKDAY_MINUTES.matcher(text).find() && !WEEKEND_MINUTES.matcher(text).find();
    }

    private static String missingProfileWeekend(Mode mode, AgentRun.Planning planning, String text) {
        return mode == Mode.PROFILE && planning.weekendMinutes() == null && WORKDAY_MINUTES.matcher(text).find()
                ? "weekendMinutes" : null;
    }

    private FeedbackInput feedbackInput(String owner, String task, Mode mode, AgentRun.Planning input, boolean keepWeekend) {
        if (mode != Mode.FEEDBACK_ADJUSTMENT || !keepWeekend || input.weekendMinutes() != null) {
            return new FeedbackInput(input, null);
        }
        Integer baseline = task == null ? null : planner.confirmedWeekendLimit(owner, task);
        if (baseline == null) return new FeedbackInput(input, "weekendMinutes");
        return new FeedbackInput(input.merge(new AgentRun.Planning(null, null, null, null, null, baseline, null, null)), null);
    }

    private record FeedbackInput(AgentRun.Planning planning, String field) {}

    private String question(List<String> fields, Mode mode) {
        return String.join("\n", fields.stream().map(field -> switch (field) {
            case "mode" -> "你想做课程答疑、创建画像、生成学习路径、生成每日计划，还是调整计划？";
            case "courseId" -> (mode == Mode.PROFILE ? "你想学习哪门课程？可以填写自定义课程，例如计量经济学。系统已有：" : "请回复课程名称，例如：")
                    + String.join("、", courses.list().stream().map(PublicCourseCatalog.Course::courseName).distinct().limit(8).toList());
            case "targetTaskId" -> "请回复要使用的阶段任务名称，或从「+」选择。" + taskNames(mode);
            case "goal" -> "你的学习目标是什么？";
            case "foundation" -> "你现在的基础怎么样？例如零基础或基础一般。";
            case "weakPoints" -> "这门课哪些内容让你觉得困难？暂时不清楚也可以告诉我。";
            case "preferences" -> "你更喜欢教材、视频、例题还是练习？也可以暂不设偏好。";
            case "availableSlots" -> "通常什么时段可以学习？例如晚上或周末；还不确定也可以。";
            case "learningHistory" -> "之前学过这门课吗？用过哪些教材或课程？没有也可以。";
            case "deadline" -> "请选择学习开始和结束日期。学习路径会沿用这个周期。";
            case "dailyMinutes" -> "请选择每天可以投入的学习时间。";
            case "feedbackChange" -> "已经选定阶段任务。后续想把每天的学习上限改成多少分钟？";
            case "weekendMinutes" -> mode == Mode.FEEDBACK_ADJUSTMENT
                    ? "还没有可沿用的周末计划。请只补充周末每天最多能学多少分钟。"
                    : "请补充周末每天最多能学多少分钟。";
            case "profileChange" -> "想更新画像里的哪项内容？例如「每天改为 45 分钟」或「资源偏好改成教材」。";
            case "pathChange" -> "想把学习路径重新安排到哪一天结束？请回复新的结束日期。";
            default -> "请补充学习信息。";
        }).toList());
    }

    private Long courseId(ChatSendDTO request, String text, Mode mode) {
        if (mode != Mode.LEARNING_QA && mode != Mode.PROFILE) return null;
        if (request.getCourseKnowledgeId() != null) return courses.require(request.getCourseKnowledgeId()).id();
        var available = courses.list();
        var named = available.stream().filter(course -> text.contains(course.courseName())).toList();
        if (named.size() == 1) return named.get(0).id();
        return null;
    }

    private String taskId(ChatSendDTO request, String text, Mode mode) {
        if (!mode.requiresTask()) return null;
        if (request.getTargetTaskId() != null && !request.getTargetTaskId().isBlank()) {
            tasks.getTaskDetail(request.getTargetTaskId(), null);
            return request.getTargetTaskId();
        }
        var available = tasks.listTasks(chatMode(mode));
        if (mode == Mode.FEEDBACK_ADJUSTMENT) {
            available = available.stream().filter(task -> Boolean.TRUE.equals(task.get("hasDailyPlan"))).toList();
        }
        if (UNCLEAR_TASK.matcher(text).find()) return null;
        var goals = available.stream().filter(task -> mentions(task.get("learningGoal"), text)).toList();
        var named = available.stream().filter(task -> mentions(task.get("courseName"), text) || mentions(task.get("title"), text)).toList();
        if (!goals.isEmpty()) return uniqueTask(named.isEmpty() ? goals : goals.stream().filter(named::contains).toList());
        return uniqueTask(named.isEmpty() ? available : named);
    }

    private static String uniqueTask(List<Map<String, Object>> candidates) {
        return candidates.size() == 1 ? candidates.get(0).get("taskId").toString() : null;
    }

    private String taskNames(Mode mode) {
        var names = tasks.listTasks(chatMode(mode)).stream()
                .filter(task -> task.get("courseName") != null)
                .map(task -> task.get("learningGoal") instanceof String goal && !goal.isBlank()
                        ? task.get("courseName") + "（" + goal + "）" : task.get("courseName").toString())
                .distinct().limit(8).toList();
        return names.isEmpty() ? "请先创建对应的画像或学习路径。" : "可选：" + String.join("、", names);
    }

    private static boolean mentions(Object value, String input) {
        return value instanceof String label && !label.isBlank() && input.contains(label);
    }

    private AgentRun.Planning planningWithPreferences(ChatSendDTO request, Mode mode, String text, List<String> fields,
                                                      String task, List<String> priorPreferences) {
        var base = planning(request, mode, text, fields);
        if (!isProfile(mode) || !ProfileMessage.mentionsResourcePreference(text)) return base;
        if (mode == Mode.PROFILE_UPDATE && task == null) return base;
        if (priorPreferences == null && mode == Mode.PROFILE_UPDATE
                && tasks.getTaskDetail(task, null).get("profile") instanceof Map<?, ?> profile
                && profile.get("resourcePreference") instanceof List<?> saved) {
            priorPreferences = saved.stream().filter(String.class::isInstance).map(String.class::cast).toList();
        }
        var preferences = ProfileMessage.resourcePreferences(text, priorPreferences);
        return new AgentRun.Planning(base.goal(), base.foundation(), base.deadline(), base.dailyMinutes(), base.startDate(),
                base.weekendMinutes(), base.weakPoints(), preferences, base.reviewMove(), base.learningHistory(), base.availableSlots());
    }

    private static AgentRun.Planning planning(ChatSendDTO request, Mode mode, String text, List<String> fields) {
        if (mode != Mode.PROFILE && mode != Mode.PROFILE_UPDATE && mode != Mode.LEARNING_PATH
                && mode != Mode.PATH_UPDATE && mode != Mode.FEEDBACK_ADJUSTMENT) return null;
        String learningHistory = null;
        String availableSlots = null;
        if (isProfile(mode)) {
            var history = HISTORY.matcher(text);
            if (history.find()) learningHistory = bounded(history.group(1).strip(), 240);
            var slots = SLOTS.matcher(text);
            if (slots.find()) availableSlots = bounded(slots.group(1).strip(), 140);
            text = SLOTS.matcher(history.replaceAll("")).replaceAll("");
        }
        var parsed = ProfileMessage.fill(text, null);
        var foundation = FOUNDATION.matcher(text);
        String experience = null;
        while (foundation.find()) {
            String found = foundation.group();
            experience = "有基础但一般".equals(found) || "基础很一般".equals(found) ? "基础一般" : found;
        }
        boolean asksGoal = fields.contains("goal");
        boolean asksFoundation = fields.contains("foundation");
        boolean asksMinutes = fields.contains("dailyMinutes");
        String goal = parsed.goal();
        var goalText = GOAL.matcher(text);
        while (goalText.find()) goal = bounded(goalText.group(1).strip(), 240);
        if (goal == null && (mode == Mode.PROFILE || mode == Mode.PROFILE_UPDATE)) {
            var stated = STATED_GOAL.matcher(text);
            if (stated.find()) goal = bounded(stated.group(1).strip(), 240);
        }
        Integer minutes = parsed.dailyMinutes();
        var daily = DAILY_MINUTES.matcher(text);
        if (minutes == null && daily.find()) minutes = minutes(daily.group(1), daily.group(2));
        if (minutes == null && (asksMinutes || fields.contains("feedbackChange"))) minutes = standaloneMinutes(text);
        var weekend = WEEKEND_MINUTES.matcher(text);
        Integer weekendMinutes = weekend.find() ? minutes(weekend.group(1), weekend.group(2)) : null;
        if (weekendMinutes == null && fields.contains("weekendMinutes")) weekendMinutes = standaloneMinutes(text);
        if (isProfile(mode)) {
            boolean correction = text.matches(".*(?:改一下|改为|改成|改到|更正|原定).*");
            var caps = new LinkedHashMap<String, Integer>();
            Integer weekday = fields.contains("dailyMinutes") ? standaloneMinutes(text) : null;
            Integer weekendCap = fields.contains("weekendMinutes") ? weekendMinutes : null;
            var times = PROFILE_TIME.matcher(text);
            while (times.find()) {
                Integer cap = minutes(times.group(2), times.group(3));
                if (cap == null) continue;
                String slot = switch (times.group(1)) {
                    case "工作日" -> "weekday";
                    case "周末", "休息日" -> "weekend";
                    default -> "daily";
                };
                Integer previous = caps.put(slot, cap);
                if (!correction && previous != null && !previous.equals(cap)) {
                    throw new ProfileConflict("同一时段有两个学习时长。请确认每个时段用多少分钟，已填信息会保留。");
                }
                switch (times.group(1)) {
                    case "工作日" -> weekday = cap;
                    case "周末", "休息日" -> weekendCap = cap;
                    default -> {
                        if (!fields.contains("weekendMinutes")) weekday = cap;
                        if (!KEEP_WEEKEND.matcher(text).find()) weekendCap = cap;
                    }
                }
            }
            minutes = weekday;
            weekendMinutes = weekendCap;
        }
        if (mode == Mode.FEEDBACK_ADJUSTMENT && (fields.contains("weekendMinutes") || weekendMinutes != null)) {
            var weekday = WORKDAY_MINUTES.matcher(text);
            if (weekday.find()) {
                minutes = minutes(weekday.group(1), weekday.group(2));
            } else if (fields.contains("weekendMinutes")) {
                minutes = null;
            } else {
                var generic = DAILY_MINUTES.matcher(WEEKEND_MINUTES.matcher(text).replaceAll(""));
                minutes = generic.find() ? minutes(generic.group(1), generic.group(2)) : null;
            }
        }
        LocalDate deadline = request.getPathEndDate();
        if (deadline == null) deadline = ChatPlanningDate.deadline(text, expectsDate(fields) || asksToEditDeadline(text));
        if (deadline == null) deadline = parsed.deadline();
        boolean bareAnswer = !fields.contains("courseId") && !ProfileMessage.mentionsResourcePreference(text)
                && !text.matches(".*(?:改一下|改为|改成|设为|不要|不知道|没想好|先不确定).*")
                && !text.isBlank() && minutes == null && deadline == null && weekendMinutes == null
                && learningHistory == null && availableSlots == null;
        if (goal == null && asksGoal && experience == null && bareAnswer) goal = bounded(text, 240);
        if (experience == null && asksFoundation && !asksGoal && !asksMinutes && bareAnswer && goal == null) {
            experience = bounded(text, 50);
        }
        return new AgentRun.Planning(goal, experience, deadline, minutes, request.getPathStartDate(),
                weekendMinutes, parsed.weakPoints(), null, null, learningHistory, availableSlots);
    }

    private static final class ProfileConflict extends RuntimeException {
        ProfileConflict(String message) { super(message); }
    }

    static String customCourseName(String text) {
        String name = text.strip().replaceFirst("^(?:我想学习的课程是|课程(?:名称)?(?:是|为)?[：:]?|我想学习|我想学|我要学|学习|学)\\s*", "")
                .replaceFirst("[。！!]+$", "").strip();
        if (name.length() < 2 || name.length() > 80 || !name.matches("[\\p{L}\\p{N} +#（）()·.\\-]+")
                || name.matches(".*(?:不知道|不确定|没想好|随便|零基础|基础一般|每天|分钟|小时|周后|学完|截止|取消|继续|构建|画像|目标|希望).*")
                || name.matches("[\\d\\s.\\-]+")) return null;
        return name;
    }


    private static Integer standaloneMinutes(String text) {
        var match = MINUTES.matcher(text.strip().replaceFirst("[。！？!?.]+$", ""));
        return match.matches() ? minutes(match.group(1), match.group(2)) : null;
    }

    private static Pattern hoursAfter(String words) {
        return Pattern.compile("(?:" + words + ")[^0-9零一二两三四五六七八九十百，,。；;]{0,8}"
                + NUMBER + "\\s*" + TIME_UNIT, Pattern.CASE_INSENSITIVE);
    }

    private static Integer minutes(String number, String unit) {
        int value = (number.matches("[0-9]+") ? Integer.parseInt(number) : chineseNumber(number))
                * ("小时".equals(unit) ? 60 : 1);
        return value >= 5 && value <= 240 ? value : null;
    }

    private static int chineseNumber(String number) {
        int sum = 0;
        int digit = 0;
        for (char character : number.replace('两', '二').toCharArray()) {
            if (character == '十' || character == '百') {
                sum += (digit == 0 ? 1 : digit) * (character == '十' ? 10 : 100);
                digit = 0;
            } else {
                digit = "零一二三四五六七八九".indexOf(character);
            }
        }
        return sum + digit;
    }

    private static String bounded(String value, int length) {
        return value.length() <= length ? value : value.substring(0, length);
    }

    private static Mode incomingMode(String mode, String text) {
        return switch (mode == null ? "" : mode) {
            case "profile_build" -> Mode.PROFILE;
            case "profile_update" -> Mode.PROFILE_UPDATE;
            case "path_build" -> Mode.LEARNING_PATH;
            case "path_update" -> Mode.PATH_UPDATE;
            case "daily_plan_build" -> Mode.DAILY_PLAN;
            case "daily_plan_update" -> Mode.FEEDBACK_ADJUSTMENT;
            case "learning_qa", "qa" -> Mode.LEARNING_QA;
            default -> route(text);
        };
    }

    private static Mode route(String text) {
        if (text.matches(".*(?:更新|修改|补充).*画像.*")) return Mode.PROFILE_UPDATE;
        if (text.matches(".*(?:更新|修改|重新规划).*?(?:学习路径|学习路线|路径).*")
                || text.matches(".*(?:学习路径|学习路线).*?(?:延期|延长|截止日期改|改到|改至).*")) return Mode.PATH_UPDATE;
        if (text.matches(".*(?:更新|调整|修改|延期|延长).*每日计划.*")
                || text.matches(".*(?:每日计划|后续计划).*?(?:延期|延长|延到|延至).*")) return Mode.FEEDBACK_ADJUSTMENT;
        if (FUTURE_TIME_CHANGE.matcher(text).find()) return Mode.FEEDBACK_ADJUSTMENT;
        if (!ProfileMessage.mentionsResourcePreference(text)
                && (text.matches(".*(?:有什么用|有何作用|用来做什么|如何运作|怎么运作|为什么|是什么意思|是什么|是怎么回事).*")
                    || text.matches(".*(?:的作用|的原理|的区别)\\s*[?？。]?$"))
                && !text.matches(".*(?:帮我|给我|请)(?:生成|制定|创建|构建|安排|做一个).*")) return Mode.LEARNING_QA;
        if (text.matches(".*(?:帮我|给我|替我|想)(?:做|弄|建|写|生成|安排|制定|列).*?(?:画像|学习档案).*")) return Mode.PROFILE;
        if (text.matches(".*(?:帮我|给我|替我|想)(?:做|弄|排|规划|列|生成|安排|制定).*?(?:学习|复习).*?(?:路径|路线|顺序).*")) return Mode.LEARNING_PATH;
        if (text.matches(".*(?:帮我|给我|替我|想)(?:做|弄|排|制定|列|安排).*?(?:每天|每日|逐日).*?(?:计划|安排|怎么学).*")) return Mode.DAILY_PLAN;
        Mode result = AgentIntentRouter.resolve(text);
        if (result != Mode.AUTO) return result;
        if (SOLE_STUDY.matcher(text).find()) return Mode.PROFILE;
        if (!ProfileMessage.mentionsResourcePreference(text) && (text.matches(".*[？?].*")
                || text.matches(".*(?:什么|如何|怎么|解释一下|解释下|解释|讲讲|讲一下|介绍一下|告诉我|说明一下|为何|原因|有何|多少|几次|哪里|哪间|哪个|怎么办|能否|是否|吗|区别|原理|举个例子|详细说|展开说).*")
                || text.matches("(?i)^(?:what|why|how|when|where|which|who|can|does|is|are)\\b.*")))
            return Mode.LEARNING_QA;
        return switch (text.strip().replaceAll("[。！？?!]+$", "")) {
            case "答疑", "课程答疑", "课程资料答疑", "学习问答" -> Mode.LEARNING_QA;
            case "画像", "建画像", "构建画像", "创建画像" -> Mode.PROFILE;
            case "路径", "构建学习路径", "生成路径" -> Mode.LEARNING_PATH;
            case "构建每日计划", "生成每日计划" -> Mode.DAILY_PLAN;
            case "调整计划", "更新每日计划" -> Mode.FEEDBACK_ADJUSTMENT;
            default -> Mode.AUTO;
        };
    }

    private static boolean qaLabelOnly(String text) {
        return text.strip().matches("(?:答疑|课程答疑|课程资料答疑|学习问答)[。！!？?]*");
    }

    private static boolean isFollowUp(String text) {
        return text.strip().matches("(?:那|那么|然后)?(?:它|这个|这里|上面|刚才|双方|两边|前者|后者).*?(?:呢|吗|[?？])")
                || text.strip().matches("(?:那)?(?:然后呢|接下来呢|具体呢|双方呢|两边呢|举个例子|再解释一下|详细说说|展开说说)[？?。]?");
    }

    private static String chatMode(Mode mode) {
        return switch (mode) {
            case LEARNING_QA -> "learning_qa";
            case PROFILE -> "profile_build";
            case PROFILE_UPDATE -> "profile_update";
            case LEARNING_PATH -> "path_build";
            case PATH_UPDATE -> "path_update";
            case DAILY_PLAN -> "daily_plan_build";
            case FEEDBACK_ADJUSTMENT -> "daily_plan_update";
            default -> "auto";
        };
    }

    private static boolean resumable(AgentRun.View run) {
        return run.status() == AgentRun.Status.QUEUED || run.status() == AgentRun.Status.RUNNING;
    }

    private static Map<String, Object> message(String content) {
        return Map.of("resultType", "chat", "routeType", "chat", "chatReply", content, "needReply", false);
    }

    private Map<String, Object> asMap(JsonNode value) {
        return json.convertValue(value, new com.fasterxml.jackson.core.type.TypeReference<>() {});
    }

    public record Turn(Map<String, Object> payload, String operation, String taskId) {}

    public record Binding(String runId, AgentRun.Confirm confirm) {}
}
