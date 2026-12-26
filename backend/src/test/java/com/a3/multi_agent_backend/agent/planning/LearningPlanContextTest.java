package com.a3.multi_agent_backend.agent.planning;
import com.a3.multi_agent_backend.agent.credential.AgentRunModels;
import com.a3.multi_agent_backend.agent.run.AgentRun.*;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO.DailyPlanItem;
import com.a3.multi_agent_backend.model.vo.PathAgentResultVO.Task;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class LearningPlanContextTest {
 final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
 final ProfilePlanningDetails profiles=mock(ProfilePlanningDetails.class);
 final ProfileMaterials materials=mock(ProfileMaterials.class);
 final LearningPlanContext context=new LearningPlanContext(null,json,materials,profiles,null);
 DailyPlanItem day(LocalDate date){
  var item=new DailyPlanItem();item.setDate(date);item.setKnowledgePoint("会计分录");item.setEstimatedMinutes(45);
  var task=new Task();task.setType("study");task.setDescription("旧动作");task.setEstimatedMinutes(45);item.setTasks(new ArrayList<>(List.of(task)));
  var detail=new LinkedHashMap<String,Object>();detail.put("budgetMinutes",45);
  detail.put("blocks",List.of(Map.of("type","study","estimatedMinutes",45,"action","旧动作")));item.setDayDetail(detail);return item;
 }
 @Test void enrichesChangedDaysButPreservesProtectedDaysAndHardTimeBudget(){
  when(profiles.confirmed("owner","profile")).thenReturn(Map.of("planningRationale","先练账户性质，针对分录困难",
   "topicGuidance",Map.of("会计分录",Map.of("reason","分录是用户自述难点","action","先判断账户性质，再说明借贷方向"))));
  when(materials.validate(anyString(),anyList())).thenReturn(List.of());
  var kept=day(LocalDate.now().minusDays(1));var changed=day(LocalDate.now().plusDays(1));
  var original=json.valueToTree(kept);
  var preview=new LinkedHashMap<String,Object>();preview.put("dailyPlans",List.of(kept,changed));
  preview.put("changes",List.of(Map.of("kind","KEEP","date",kept.getDate().toString()),Map.of("kind","REPLAN","date",changed.getDate().toString())));
  preview.put("personalizationNotes",List.of("本课程未匹配薄弱点「分录总错」，请核对知识点名称。","资源偏好未填写，使用课程文字摘要。","保留已完成计划"));
  context.enrich("owner","profile",preview);
  assertThat((com.fasterxml.jackson.databind.JsonNode)json.valueToTree(kept)).isEqualTo(original);
  assertThat(changed.getTasks().get(0).getDescription()).contains("判断账户性质");
  assertThat(changed.getEstimatedMinutes()).isEqualTo(45);
  assertThat(changed.getDayDetail().get("budgetMinutes")).isEqualTo(45);
  assertThat(preview.get("personalizationNotes")).isEqualTo(List.of("保留已完成计划"));
  assertThat(preview.get("generationSource")).isEqualTo("MODEL_ASSISTED");
 }
 @Test void generatedRationaleCannotReplaceTheCalculatedPathOverview(){
  when(profiles.confirmed("owner","profile")).thenReturn(Map.of("planningRationale","学习周期约 11 个月"));
  when(materials.validate(anyString(),anyList())).thenReturn(List.of());
  var preview = new LinkedHashMap<String,Object>();
  preview.put("learningDays", 11);
  preview.put("totalBudgetMinutes", 660);
  preview.put("learningPath", Map.of("overview","2027-01-05 至 2027-01-15，共 11 个学习日，合计 660 分钟。"));
  context.enrich("owner","profile",preview);
  assertThat(json.valueToTree(preview).at("/learningPath/overview").asText())
          .contains("11 个学习日", "660 分钟").doesNotContain("个月");
 }

 @Test void timedAdviceDoesNotOverwriteTheActualTaskBudget(){
  when(profiles.confirmed("owner","profile")).thenReturn(Map.of("topicGuidance",
   Map.of("会计分录",Map.of("reason","优先补基础","action","花15 分钟练习账户分类"))));
  when(materials.validate(anyString(),anyList())).thenReturn(List.of());
  var item=day(LocalDate.of(2027,1,5));
  item.setEstimatedMinutes(22);
  item.getTasks().get(0).setEstimatedMinutes(22);
  item.getDayDetail().put("blocks",List.of(Map.of("type","study","taskIndex",0,"estimatedMinutes",22,"action","按预算练习")));
  var preview=new LinkedHashMap<String,Object>();
  preview.put("dailyPlans",List.of(item));
  context.enrich("owner","profile",preview);
  assertThat(item.getTasks().get(0).getDescription()).doesNotContain("15 分钟");
  assertThat(json.valueToTree(item.getDayDetail()).at("/blocks/0/action").asText()).doesNotContain("15 分钟");
  assertThat(item.getTasks().get(0).getEstimatedMinutes()).isEqualTo(22);
 }

 @Test void modelAssistedAdviceIsNotOverwrittenByTheLegacyTextRewriter(){
  var models=mock(AgentRunModels.class);
  var rewriter=new PlanningEnricher(models,json,mock(ContentSafetyService.class));
  var draft=new Draft("draft",1,"base",Mode.LEARNING_PATH,null,"task",Map.of("generationSource","MODEL_ASSISTED"));
  assertThat(rewriter.enrich("owner",draft,()->false)).isSameAs(draft);verifyNoInteractions(models);
 }
 @Test void dailyAdviceKeepsConfirmedPathTopicsWhenFeedbackChangesTheContext(){
  var jdbc=mock(org.springframework.jdbc.core.JdbcTemplate.class);
  var coach=mock(com.a3.multi_agent_backend.agent.run.StarConversationAgent.class);
  var row=new LinkedHashMap<String,Object>();row.put("profile_id","profile");row.put("path_id","path");
  row.put("slots_json","{}");row.put("course_name","会计学");row.put("learning_goal","准备期末");row.put("foundation_level","基础一般");
  when(jdbc.queryForList(anyString(),eq("task"),eq("owner"))).thenReturn(List.of(row));
  when(jdbc.queryForList(anyString(),eq(String.class),eq("path"),eq("owner"))).thenReturn(List.of("会计分录"));
  when(jdbc.update(anyString(),any(),any(),any(),any(),any())).thenReturn(1);
  when(materials.validate(anyString(),anyList())).thenReturn(List.of());
  when(coach.learningOutline(anyMap(),eq(List.of("会计分录")),anyList())).thenReturn(
   new com.a3.multi_agent_backend.agent.run.StarConversationAgent.LearningOutline("依据反馈改进练习",
    List.of(new com.a3.multi_agent_backend.agent.run.StarConversationAgent.TopicAdvice("会计分录","独立做题困难","拆成账户与方向两步练习"))));
  new LearningPlanContext(jdbc,json,materials,profiles,coach).ensure("owner","task",true);
  verify(coach).learningOutline(anyMap(),eq(List.of("会计分录")),anyList());
 }
}
