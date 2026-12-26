package com.a3.multi_agent_backend.agent.planning;

import com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval;
import com.a3.multi_agent_backend.agent.run.AgentRun.MaterialLink;
import com.a3.multi_agent_backend.agent.run.StarConversationAgent;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO.DailyPlanItem;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;

/** Joins explicit learner facts, recorded activity and authorized document excerpts before planning. */
@Service
public class LearningPlanContext {
    private static final Pattern TIMED_ACTION = Pattern.compile(
            "(?i)(?:[0-9０-９]+(?:[.．][0-9０-９]+)?|[零一二两三四五六七八九十百半]+)\\s*(?:分钟|小时|min(?:ute)?s?\\b|hours?\\b)");
    private static final Pattern EXCLUSIVE_SCOPE = Pattern.compile("(?:只|仅)(?:想|需要)?(?:学(?:习)?|复习|看|考)\\s*([^，,。；;]+)");
    private static final Pattern MASTERED = Pattern.compile("(?:已经|已)(?:会|掌握|学过)\\s*([^，,。；;]+)");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ProfileMaterials materials;
    private final ProfilePlanningDetails details;
    private final StarConversationAgent conversation;

    public LearningPlanContext(JdbcTemplate jdbc, ObjectMapper json, ProfileMaterials materials,
                                ProfilePlanningDetails details, StarConversationAgent conversation) {
        this.jdbc=jdbc; this.json=json; this.materials=materials; this.details=details; this.conversation=conversation;
    }

    public void ensure(String owner, String taskId) {
        ensure(owner,taskId,false);
    }
    public void ensure(String owner,String taskId,boolean preservePathTopics) {
        var rows=jdbc.queryForList("""
            SELECT s.profile_id,s.course_id,s.slots_json,t.path_id,p.course_name,p.learning_goal,p.foundation_level,p.weak_points
            FROM stage_task t JOIN learning_profile p ON p.profile_id=t.profile_id AND p.user_id=t.user_id
            JOIN agent_profile_plan_settings s ON s.profile_id=p.profile_id COLLATE utf8mb4_unicode_ci
            WHERE t.task_id=? AND t.user_id=? AND t.status='active'
            """,taskId,owner);
        if(rows.isEmpty())throw new BusinessException(404,"阶段任务不存在");
        var row=rows.get(0);
        String original=row.get("slots_json").toString();
        var metadata=decode(original);
        String course=row.get("course_name").toString();
        var selected = preservePathTopics ? materials.validate(owner, links(metadata)) : materials.latestReady(owner, links(metadata));
        var context=new LinkedHashMap<String,Object>();
        context.put("courseName",course);
        context.put("learningGoal",row.get("learning_goal"));
        context.put("foundationLevel",row.get("foundation_level"));
        context.put("weakPoints",row.get("weak_points"));
        context.put("discoveryDetails",metadata.getOrDefault("discoveryDetails",Map.of()));
        context.put("dailyMinutes",metadata.get("dailyMinutes"));
        context.put("deadline",metadata.get("deadline"));
        context.put("linkedMaterials",selected);
        context.put("learningObservations",details.observations(owner,course));
        List<String> fixedTopics=preservePathTopics && row.get("path_id")!=null ? jdbc.queryForList("""
            SELECT m.target FROM learning_path_milestone m JOIN learning_path p ON p.path_id=m.path_id
            WHERE m.path_id=? AND p.user_id=? AND m.type='milestone' ORDER BY m.sort_order,m.milestone_id
            """,String.class,row.get("path_id"),owner).stream().filter(Objects::nonNull)
                .flatMap(target->Arrays.stream(target.split("、"))).filter(topic->!topic.isBlank()).distinct().toList():List.of();
        context.put("fixedPathTopics",fixedTopics);
        String scope = studyScope(row.get("learning_goal"), metadata);
        String mastered = statedTopic(MASTERED, row.get("foundation_level"));
        if (scope != null) context.put("declaredStudyScope", scope);
        if (mastered != null) context.put("masteredTopic", mastered);
        String fingerprint=Bm25CourseRetrieval.sha256(encode(context));
        if(fingerprint.equals(metadata.get("planningContextHash")))return;
        List<String> catalogTopics=!fixedTopics.isEmpty() ? fixedTopics : row.get("course_id")==null ? List.of() : jdbc.queryForList("""
            SELECT k.name FROM course_knowledge_point k JOIN course_knowledge_graph c
              ON c.course_name=k.course_name AND c.course_version=k.course_version
            WHERE c.id=? ORDER BY k.chapter_no,k.id LIMIT 40
            """,String.class,row.get("course_id"));
        var chapters = ProfileMaterials.numberedChapters(selected);
        List<String> orderedTopics = chapters.keySet().stream().toList();
        boolean useCoursePack = row.get("course_id") == null && !orderedTopics.isEmpty() && orderedTopics.containsAll(fixedTopics);
        boolean scopedMaterials = !selected.isEmpty() && (scope != null || mastered != null);
        List<String> scheduledTopics;
        if (!fixedTopics.isEmpty()) {
            scheduledTopics = fixedTopics;
        } else if (scopedMaterials) {
            scheduledTopics = scopedMaterialTopics(selected, scope, mastered);
        } else {
            scheduledTopics = orderedTopics;
        }
        var outline = useCoursePack || scopedMaterials
                ? new StarConversationAgent.LearningOutline("按已选课件的章节顺序安排学习，考试范围以用户补充为准。",
                    scheduledTopics.stream().map(title -> new StarConversationAgent.TopicAdvice(title,
                            "已选课件包含此章", "阅读课件，从定义、规则和示例中整理本章要点，并独立复述。")).toList())
                : conversation.learningOutline(context,catalogTopics,selected.isEmpty() ? List.of() : materials.read(owner,selected,
                    Objects.toString(row.get("learning_goal"),course)+" "+Objects.toString(row.get("weak_points"),"")));
        var guidance=new LinkedHashMap<String,Object>();
        for(var topic:outline.topics())guidance.put(topic.title(),Map.of("reason",topic.reason(),"action",topic.action()));
        if ((row.get("course_id") == null || scopedMaterials) && fixedTopics.isEmpty()) {
            metadata.put("suggestedTopics",outline.topics().stream().map(StarConversationAgent.TopicAdvice::title).toList());
            metadata.put("topicOrigin", scopedMaterials ? "MATERIAL_SCOPED" : useCoursePack ? "MATERIAL_CHAPTERS" : "MODEL_SUGGESTED");
        }
        metadata.put("linkedMaterials",selected);
        metadata.put("topicGuidance",guidance);
        metadata.put("planningRationale",outline.rationale());
        metadata.put("learningObservations",context.get("learningObservations"));
        metadata.put("planningContextHash",fingerprint);
        // Provider calls hold no database lock; a concurrent profile change invalidates this enrichment.
        int changed=jdbc.update("""
            UPDATE agent_profile_plan_settings SET slots_json=? WHERE profile_id=? AND slots_json=?
              AND EXISTS(SELECT 1 FROM stage_task WHERE task_id=? AND user_id=? AND status='active')
            """,encode(metadata),row.get("profile_id"),original,taskId,owner);
        if(changed!=1)throw new BusinessException(409,"画像已变化，请按最新画像重新生成方案");
    }

    public void enrich(String owner, String profileId, Map<String,Object> preview) {
        var saved=details.confirmed(owner,profileId);
        for(String key:List.of("discoveryDetails","profileSummary","linkedMaterials","planningRationale","learningObservations"))
            if(saved.get(key)!=null)preview.put(key,saved.get(key));
        var recorded = links(saved);
        var selected = preview.containsKey("learningPath") && !recorded.isEmpty()
                ? materials.latestReady(owner, recorded) : materials.validate(owner, recorded);
        if (!selected.equals(recorded)) preview.put("linkedMaterials", selected);
        JsonNode guidance=json.valueToTree(saved.getOrDefault("topicGuidance",Map.of()));
        if(!guidance.isEmpty()) {
            boolean materialChapters = "MATERIAL_CHAPTERS".equals(saved.get("topicOrigin"))
                    || "MATERIAL_SCOPED".equals(saved.get("topicOrigin"));
            preview.put("generationSource", materialChapters ? "RULE" : "MODEL_ASSISTED");
            if (materialChapters) preview.put("knowledgeSource", "MATERIAL_CHAPTERS");
            if(preview.get("personalizationNotes") instanceof List<?> notes)
                preview.put("personalizationNotes",notes.stream().filter(note->!(note instanceof String text)
                        || !text.startsWith("本课程未匹配薄弱点") && !text.equals("资源偏好未填写，使用课程文字摘要。")).toList());
        }
        var cache=new HashMap<String,List<Map<String,Object>>>();
        var chapters = ProfileMaterials.numberedChapters(selected);
        var sourceTopics = chapters.isEmpty() ? materialTopicLinks(selected) : chapters;
        if(preview.get("learningPath") instanceof Map<?,?> raw) {
            var path=new LinkedHashMap<String,Object>();raw.forEach((key,value)->path.put(key.toString(),value));
            var coverage = materials.coverage(owner, selected);
            if (!coverage.isEmpty()) {
                var byId = new LinkedHashMap<String, Map<String, Object>>();
                coverage.forEach(row -> byId.put(row.get("materialId").toString(), row));
                var ordered = new ArrayList<Map<String, Object>>();
                for (var chapter : chapters.entrySet()) {
                    var row = byId.remove(chapter.getValue().materialId());
                    if (row != null) {
                        row.put("chapter", chapter.getKey());
                        ordered.add(row);
                    }
                }
                ordered.addAll(byId.values());
                path.put("materialCoverage", ordered);
            }
            if(path.get("milestones") instanceof List<?> markers)for(Object marker:markers) {
                if(!(marker instanceof Map<?,?> stage) || !(stage.get("detail") instanceof Map<?,?> rawDetail))continue;
                @SuppressWarnings("unchecked") var detail=(Map<String,Object>)rawDetail;
                String target=Objects.toString(stage.get("target"),Objects.toString(stage.get("title"),""));
                apply(owner,target,selected,sourceTopics,guidance,detail,cache);
            }
            preview.put("learningPath",path);
        }
        Set<String> changedDates=new HashSet<>();
        boolean adjustment=preview.get("changes") instanceof List<?>;
        if(preview.get("changes") instanceof List<?> changes)for(Object raw:changes) {
            if(raw instanceof Map<?,?> change && !"KEEP".equals(change.get("kind"))) {
                if (!"REVIEW".equals(change.get("kind"))) changedDates.add(Objects.toString(change.get("date"),""));
                if(change.get("targetDate")!=null)changedDates.add(change.get("targetDate").toString());
            }
        }
        if(preview.get("dailyPlans") instanceof List<?> plans)for(Object raw:plans) {
            if(!(raw instanceof DailyPlanItem item) || item.getDayDetail()==null
                    || adjustment && !changedDates.contains(item.getDate().toString()))continue;
            @SuppressWarnings("unchecked") var detail=(Map<String,Object>)item.getDayDetail();
            apply(owner,item.getKnowledgePoint(),selected,sourceTopics,guidance,detail,cache);
            List<?> citations = detail.get("materialResources") instanceof List<?> list ? list : List.of();
            if (!citations.isEmpty()) {
                item.getTasks().stream().filter(task -> "reading".equals(task.getType()))
                        .forEach(task -> {
                            String title = Objects.toString(task.getTitle(), "梳理课程要点");
                            if (!title.startsWith("阅读课程资料")) {
                                task.setTitle(detail.containsKey("topicStudyDay") ? "阅读课程资料 · " + title : "阅读课程资料");
                            }
                        });
            }
            String action=Objects.toString(detail.get("suggestedAction"),"");
            if (TIMED_ACTION.matcher(action).find()) {
                detail.remove("suggestedAction");
                action = "";
            }
            if (detail.containsKey("topicStudyDay")) action = "";
            if ((!citations.isEmpty() || !action.isBlank()) && detail.get("blocks") instanceof List<?> blocks) {
                var updated=new ArrayList<Map<String,Object>>();
                boolean used=false;
                for(Object block:blocks) {
                    var copy=json.convertValue(block,new TypeReference<LinkedHashMap<String,Object>>(){});
                    if (!citations.isEmpty() && !"buffer".equals(copy.get("type"))) {
                        var combined = new ArrayList<>();
                        if (copy.get("resources") instanceof List<?> current) combined.addAll(current);
                        combined.addAll(citations);
                        copy.put("resources", combined);
                    }
                    if (!action.isBlank() && !used && !"buffer".equals(copy.get("type")) && !"review".equals(copy.get("type"))) {
                        copy.put("action", action);
                        int taskIndex = ((Number) copy.getOrDefault("taskIndex", 0)).intValue();
                        if (taskIndex >= 0 && taskIndex < item.getTasks().size()) {
                            item.getTasks().get(taskIndex).setDescription(action);
                        }
                        used = true;
                    }
                    updated.add(copy);
                }
                detail.put("blocks",updated);
            }
        }
    }

    private static String statedTopic(Pattern rule, Object statement) {
        var match = rule.matcher(Objects.toString(statement, ""));
        return match.find() ? clip(match.group(1).strip(), 40) : null;
    }

    private static String studyScope(Object goal, Map<String, Object> metadata) {
        String scope = statedTopic(EXCLUSIVE_SCOPE, goal);
        if (scope == null && metadata.get("discoveryDetails") instanceof Map<?, ?> answers) {
            scope = statedTopic(EXCLUSIVE_SCOPE, answers.get("examScope"));
        }
        return scope;
    }

    List<String> scopedTopics(String owner, String goal, String foundation, Map<String, Object> metadata) {
        String scope = studyScope(goal, metadata);
        String mastered = statedTopic(MASTERED, foundation);
        if (scope == null && mastered == null) return List.of();
        var selected = materials.latestReady(owner, links(metadata));
        return selected.isEmpty() ? List.of() : scopedMaterialTopics(selected, scope, mastered);
    }

    private static List<String> scopedMaterialTopics(List<MaterialLink> selected, String scope, String mastered) {
        var chapters = ProfileMaterials.numberedChapters(selected);
        var topics = chapters.isEmpty() ? materialTopicLinks(selected) : chapters;
        List<String> relevant = topics.keySet().stream()
                .filter(topic -> mastered == null || !compactTopic(topic).contains(compactTopic(mastered)))
                .filter(topic -> scope == null || compactTopic(topic).contains(compactTopic(scope)))
                .toList();
        if (!relevant.isEmpty()) return relevant;
        if (scope != null) return List.of(scope);
        throw new BusinessException(409, "已选课件只覆盖已掌握的内容，请补充接下来的范围或课件");
    }

    private static String compactTopic(String topic) {
        return topic.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    private static Map<String, MaterialLink> materialTopicLinks(List<MaterialLink> selected) {
        var topics = new LinkedHashMap<String, MaterialLink>();
        for (var link : selected) {
            String title = clip(link.title().replaceFirst("(?i)\\.(pdf|docx|pptx|txt)$", "")
                    .replace('、', ' ').strip(), 40);
            if (title.isBlank()) title = "课件 " + (topics.size() + 1);
            if (topics.containsKey(title)) title = clip(title, 33) + " · " + (topics.size() + 1);
            topics.put(title, link);
        }
        return topics;
    }

    private void apply(String owner,String target,List<MaterialLink> selected,Map<String,MaterialLink> chapters,
                       JsonNode guidance,Map<String,Object> detail,
                         Map<String,List<Map<String,Object>>> cache) {
        var reasons=new ArrayList<String>();var actions=new ArrayList<String>();
        guidance.fields().forEachRemaining(entry->{
            if(target!=null && target.contains(entry.getKey())) {
                reasons.add(entry.getValue().path("reason").asText());actions.add(entry.getValue().path("action").asText());
            }
        });
        if(!reasons.isEmpty())detail.put("planningReasons",reasons);
        if(!actions.isEmpty())detail.put("suggestedAction",clip(String.join("；",actions),180));
        if(selected.isEmpty() || target==null || target.isBlank())return;
        var resources=cache.computeIfAbsent(target,key->topicEvidence(owner, selected, chapters, key).stream().map(source->{
            var reference=new LinkedHashMap<>(source);reference.remove("excerpt");
            reference.put("resourceType","MATERIAL_SEGMENT");return (Map<String,Object>)reference;
        }).toList());
        if(!resources.isEmpty())detail.put("materialResources",resources);
    }

    private List<Map<String, Object>> topicEvidence(String owner, List<MaterialLink> selected,
                                                    Map<String, MaterialLink> chapters, String target) {
        var exact = chapters.entrySet().stream().filter(entry -> Arrays.asList(target.split("、")).contains(entry.getKey())).toList();
        if (exact.isEmpty()) return materials.related(owner, selected, target);
        var resources = new ArrayList<Map<String, Object>>();
        for (var chapter : exact) {
            var link = chapter.getValue();
            String topic = chapter.getKey().replaceFirst("^第 \\d+ 章 · ", "");
            var matched = materials.related(owner, List.of(link), topic);
            resources.addAll(matched.isEmpty() ? materials.firstEvidence(owner, link) : matched);
        }
        return resources;
    }

    public void validate(String owner,Map<String,Object> preview) { materials.validateForCommit(owner,links(preview)); }

    void savePathMaterialVersions(String owner, String profileId, Map<String, Object> preview) {
        var selected = links(preview);
        if (selected.isEmpty()) return;
        var saved = jdbc.queryForList("""
                SELECT slots_json FROM agent_profile_plan_settings WHERE profile_id=?
                  AND EXISTS (SELECT 1 FROM learning_profile WHERE profile_id=? AND user_id=?)
                FOR UPDATE
                """, String.class, profileId, profileId, owner);
        if (saved.isEmpty()) throw new BusinessException(409, "学习画像已变化，请重新生成路径");
        var metadata = decode(saved.get(0));
        if (selected.equals(links(metadata))) return;
        metadata.put("linkedMaterials", selected);
        for (String key : List.of("planningContextHash", "topicGuidance", "planningRationale", "suggestedTopics", "topicOrigin")) {
            metadata.remove(key);
        }
        jdbc.update("UPDATE agent_profile_plan_settings SET slots_json=? WHERE profile_id=?", encode(metadata), profileId);
    }
    private List<MaterialLink> links(Map<String,Object> context) {
        if(!(context.get("linkedMaterials") instanceof List<?> values))return List.of();
        try {return json.convertValue(values,new TypeReference<List<MaterialLink>>(){});}
        catch(IllegalArgumentException invalid){throw new BusinessException(400,"资料关联格式无效，请重新选择");}
    }
    private Map<String,Object> decode(String value) {
        try {return json.readValue(value,new TypeReference<>(){});}
        catch(Exception invalid){throw new BusinessException(409,"画像配置无法读取，请重新生成画像");}
    }
    private String encode(Object value) {
        try {return json.writeValueAsString(value);}
        catch(Exception invalid){throw new IllegalStateException("Cannot encode planning context",invalid);}
    }
    private static String clip(String value,int max){return value.substring(0,Math.min(max,value.length()));}
}
