package com.a3.multi_agent_backend.agent.material;

import com.a3.multi_agent_backend.agent.planning.NativeStudyPlanner;
import com.a3.multi_agent_backend.agent.planning.ProfileMaterials;
import com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails;
import com.a3.multi_agent_backend.agent.run.AgentRun.*;
import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.service.DailyPlanProtection;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@ActiveProfiles("demo")
@SpringBootTest(properties={"app.env-imports=optional:file:./.env.profile-test-unused[.properties]","agent.runtime.worker-enabled=false"})
class ProfileMaterialPlanningIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ProfileMaterials tools;
    @Autowired AgentMaterialIndex index;
    @Autowired NativeStudyPlanner planner;
    @Autowired com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog catalog;
    @Autowired com.a3.multi_agent_backend.agent.planning.StudyDayGuide guide;
    @Autowired com.a3.multi_agent_backend.agent.planning.LearningPlanContext planContext;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.a3.multi_agent_backend.agent.AgentModelClients models;
    @Autowired ProfilePlanningDetails details;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager transactions;
    String owner;
    @BeforeEach void user(){
        owner=UUID.randomUUID().toString().replace("-","");
        jdbc.update("INSERT INTO `user`(id,mobile,password) VALUES(?,?,?)",owner,owner.substring(0,18),"test-only");
        ThreadLocalUtil.set(Map.of("id",owner));
    }
    @AfterEach void clear(){ThreadLocalUtil.remove();}
    String material(String user,String text){
        String id="MAT"+UUID.randomUUID().toString().replace("-","").substring(0,20).toUpperCase(Locale.ROOT);
        jdbc.update("""
            INSERT INTO agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,version,status,course_name)
            VALUES(?,?,'lecture.txt','txt',100,?,'分录课件',1,'READY','会计学')
            """,id,user,"a".repeat(64));
        jdbc.update("""
            INSERT INTO agent_material_segment(material_id,user_id,version,seq,locator,text,char_count,content_hash)
            VALUES(?,?,1,1,'第1段',?,?,?)
            """,id,user,text,text.length(),com.a3.multi_agent_backend.agent.retrieval.Bm25CourseRetrieval.sha256(text));
        index.write(user,id,1,"分录课件",Set.of());
        return id;
    }
    Planning profile(List<MaterialLink> links){
        return new Planning("通过期末考试","基础一般",DailyPlanProtection.today().plusDays(14),45,null,null,List.of("会计分录"),null)
                .withCourseName("会计学").withDiscovery(new Discovery(List.of(),Map.of("examScope","第一到三章","materials","老师课件"),true,
                        new ProfileDialogue(null,null,null,"每天45分钟，先练借贷判断。",List.of("examScope","materials"),links)));
    }
    @Test void selectedSearchNeverIncludesUnselectedOrOtherOwnersFiles(){
        String selected=material(owner,"借贷记账法：资产增加记借方，负债增加记贷方。");
        material(owner,"借贷记账法：这份没有被选择，不得进入规划。");
        String outsider=material("other-"+owner.substring(0,12),"借贷记账法：别人的私有资料。");
        var links=tools.select(owner,List.of(selected));
        assertThat(tools.read(owner,links,"借贷记账法")).isNotEmpty().allSatisfy(source->{
            assertThat(source.get("materialId")).isEqualTo(selected);
            assertThat(source.get("contentHash")).isNotNull();
            assertThat(source.get("excerpt")).asString().doesNotContain("不得进入","别人的");
        });
        assertThatThrownBy(()->tools.select(owner,List.of(outsider))).isInstanceOf(BusinessException.class);
    }
    @Test void everySelectedChapterContributesEvidenceToThePathAndDailyPlans() throws Exception {
        var ids = new ArrayList<String>();
        for (int chapter = 11; chapter >= 1; chapter--) {
            String id = material(owner, "知识点 " + chapter + " 的术语、规则和例题。");
            String type = chapter % 2 == 0 ? "pdf" : "pptx";
            String file = "ch" + chapter + "_知识点 " + chapter + "." + type;
            jdbc.update("UPDATE agent_material SET title=?,file_name=?,file_ext=?,page_count=1 WHERE id=?", file, file, type, id);
            jdbc.update("UPDATE agent_material_segment SET page_no=1,locator=? WHERE material_id=?",
                    "pdf".equals(type) ? "第 1 页" : "第 1 张幻灯片", id);
            ids.add(id);
        }
        var links = tools.select(owner, ids);
        assertThat(tools.read(owner, links, "知识点").stream().map(source -> source.get("materialId")).distinct()).hasSize(11);
        var draft = planner.prepare(owner,Mode.PROFILE,null,null,profile(links));
        var tx = new TransactionTemplate(transactions);
        var committed = tx.execute(status -> planner.confirm(owner,draft));
        String task = committed.get("taskId").toString();
        String profileId = committed.get("profileId").toString();
        planContext.ensure(owner, task);
        var path = planner.prepare(owner, Mode.LEARNING_PATH, null, task, new Planning(null,null,null,null,null,null,null,null));
        var pathJson = json.valueToTree(path.preview()).path("learningPath");
        assertThat(pathJson.path("materialCoverage")).hasSize(11);
        assertThat(pathJson.at("/materialCoverage/0/chapter").asText()).startsWith("第 1 章");
        assertThat(pathJson.at("/materialCoverage/10/chapter").asText()).startsWith("第 11 章");
        for (int chapter = 1; chapter <= 11; chapter++) {
            assertThat(pathJson.at("/milestones/" + chapter + "/detail/materialResources/0/materialId").asText())
                    .isEqualTo(ids.get(11 - chapter));
        }
        tx.execute(status -> planner.confirm(owner, path));
        planContext.ensure(owner, task, true);
        var daily = planner.prepare(owner, Mode.DAILY_PLAN, null, task, new Planning(null,null,null,null,null,null,null,null));
        var plans = json.valueToTree(daily.preview()).path("dailyPlans");
        assertThat(plans).isNotEmpty().allSatisfy(day -> {
            assertThat(day.at("/dayDetail/materialResources/0/locator").asText()).contains("第 1");
            assertThat(day.at("/dayDetail/materialResources/0/version").asInt()).isEqualTo(1);
            assertThat(day.at("/tasks/0/title").asText()).startsWith("阅读课程资料");
        });
        org.mockito.Mockito.verify(models, org.mockito.Mockito.never()).decision(
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());

        var saved = tx.execute(status -> planner.confirm(owner, daily));
        String firstDay = json.valueToTree(saved).at("/dailyPlans/0/dailyPlanId").asText();
        org.mockito.Mockito.when(models.decision(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(json.readTree("""
                {"sections":[{"title":"知识点","explanation":"根据片段解释术语。",
                "example":"原创练习：给出一条规则，判断如何应用。","check":"能够独立解释规则。","sourceIndexes":[1]}]}
                """));
        var rejected = json.createObjectNode();
        rejected.putArray("sections").addObject().put("title", "会计等式").put("explanation", "核对等式")
                .put("example", "资产 300,000 + 费用 55,000 = 355,000，负债 100,000 + 所有者权益 200,000 + 收入 80,000 = 355,000，两边相等。")
                .put("check", "独立验算").putArray("sourceIndexes").add(1);
        var valid = rejected.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) valid.at("/sections/0")).put("example",
                "负债 100,000 + 所有者权益 200,000 + 收入 80,000 = 380,000。");
        org.mockito.Mockito.when(models.decision(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(rejected, valid);
        var learning = guide.prepare(owner, profileId, firstDay);
        var cached = guide.prepare(owner, profileId, firstDay);
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(learning.at("/sections/0/sources/0/materialId").asText()).isEqualTo(ids.get(10));
            softly.assertThat(learning.at("/sections/0/example").asText()).contains("380,000");
            softly.assertThat(cached.toString()).isEqualTo(learning.toString());
        });
        org.mockito.Mockito.verify(models, org.mockito.Mockito.times(2)).decision(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any());
    }

    @Test void weekdayPlansPersistStudyDayOrdinalsAndAuthorizedBlockReferences() {
        var first = DailyPlanProtection.today().plusDays(1)
                .with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));
        String notes = material(owner, "会计分录：借贷记账法与会计分录规则。");
        jdbc.update("UPDATE agent_material SET title='ch1_会计分录.pdf', file_name='ch1_会计分录.pdf', file_ext='pdf' WHERE id=?", notes);
        var seed = profile(tools.select(owner, List.of(notes)));
        var input = seed.merge(new Planning(null, null, first.plusDays(15), 120, first, 0, null, null));
        var tx = new TransactionTemplate(transactions);
        var profile = tx.execute(status -> planner.confirm(owner, planner.prepare(owner, Mode.PROFILE, null, null, input)));
        String task = profile.get("taskId").toString();
        planContext.ensure(owner, task);
        var empty = new Planning(null, null, null, null, null, null, null, null);
        tx.execute(status -> planner.confirm(owner, planner.prepare(owner, Mode.LEARNING_PATH, null, task, empty)));
        var daily = planner.prepare(owner, Mode.DAILY_PLAN, null, task, empty);
        var saved = json.valueToTree(tx.execute(status -> planner.confirm(owner, daily))).path("dailyPlans");
        assertThat(saved).hasSize(12);
        SoftAssertions.assertSoftly(softly -> {
            for (int i = 0; i < saved.size(); i++) {
                softly.assertThat(saved.get(i).path("title").asText()).startsWith("第 " + (i + 1) + " 天");
                softly.assertThat(saved.get(i).at("/dayDetail/blocks/0/resources/0/materialId").asText()).isEqualTo(notes);
            }
            softly.assertThat(saved.get(8).path("date").asText()).isEqualTo(first.plusDays(10).toString());
        });
    }

    @Test void scopedPrivateTransportNotesTakePriorityOverThePublicOutline() throws Exception {
        var catalog = (com.a3.multi_agent_backend.agent.retrieval.PublicCourseCatalog)
                org.springframework.test.util.ReflectionTestUtils.getField(planner, "catalog");
        long courseId = catalog.list().stream().filter(course -> course.courseName().equals("计算机网络"))
                .findFirst().orElseThrow().id();
        var ids = List.of(material(owner, "传输层 TCP 可靠传输，确认、重传和序号。"),
                material(owner, "传输层 UDP 端口与 TCP 流量控制。"));
        jdbc.update("UPDATE agent_material SET file_name='传输层 TCP 可靠传输.docx',title='传输层 TCP 可靠传输',file_ext='docx',course_name='计算机网络' WHERE id=?", ids.get(0));
        jdbc.update("UPDATE agent_material SET file_name='传输层 UDP 与流量控制.pdf',title='传输层 UDP 与流量控制',file_ext='pdf',course_name='计算机网络' WHERE id=?", ids.get(1));
        String firstCatalogTopic = jdbc.queryForObject("""
                SELECT k.name FROM course_knowledge_point k JOIN course_knowledge_graph g
                  ON g.course_name=k.course_name AND g.course_version=k.course_version
                WHERE g.id=? ORDER BY k.chapter_no,k.id LIMIT 1
                """, String.class, courseId);
        var outline = json.createObjectNode().put("rationale", "学习周期约 11 个月");
        outline.putArray("topics").addObject().put("title", firstCatalogTopic)
                .put("reason", "原有公开大纲").put("action", "开始学习");
        org.mockito.Mockito.when(models.decision(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(outline);
        var start = DailyPlanProtection.today().plusDays(1);
        var input = new Planning("只学传输层", "已会 IP 子网划分", start.plusDays(10), 60, start, 60, null, null)
                .withCourseName("计算机网络").withDiscovery(profile(tools.select(owner, ids)).discovery());
        var tx = new TransactionTemplate(transactions);
        var saved = tx.execute(status -> planner.confirm(owner, planner.prepare(owner, Mode.PROFILE, courseId, null, input)));
        String task = saved.get("taskId").toString();
        planContext.ensure(owner, task);
        var empty = new Planning(null, null, null, null, null, null, null, null);
        var path = planner.prepare(owner, Mode.LEARNING_PATH, null, task, empty);
        var pathJson = json.valueToTree(path.preview()).path("learningPath");
        assertThat(pathJson.at("/milestones/1/target").asText()).contains("传输层").doesNotContain(firstCatalogTopic);
        tx.execute(status -> planner.confirm(owner, path));
        var daily = planner.prepare(owner, Mode.DAILY_PLAN, null, task, empty);
        var committed = json.valueToTree(tx.execute(status -> planner.confirm(owner, daily)));
        String dayId = committed.at("/dailyPlans/0/dailyPlanId").asText();
        org.mockito.Mockito.when(models.decision(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any())).thenReturn(json.readTree("""
                {"sections":[{"title":"传输层","explanation":"TCP 使用确认和重传。",
                "example":"判断未收到确认时的处理。","check":"能解释确认的用途。","sourceIndexes":[1]}]}
                """));
        var lesson = guide.prepare(owner, saved.get("profileId").toString(), dayId);
        assertThat(lesson.at("/sections/0/sources/0/materialId").asText()).isIn(ids);
    }

    @Test void regeneratedPathFollowsTheReadyReplacementInTheSameMaterialChain() {
        String old = material(owner, "会计分录旧版");
        var tx = new TransactionTemplate(transactions);
        long course = catalog.list().stream().filter(item -> item.courseName().equals("计算机网络")).findFirst().orElseThrow().id();
        var profile = tx.execute(status -> planner.confirm(owner, planner.prepare(owner, Mode.PROFILE, course, null,
                profile(tools.select(owner, List.of(old))))));
        String task = profile.get("taskId").toString();
        var planning = new Planning(null, null, null, null, null, null, null, null);
        var initial = planner.prepare(owner, Mode.LEARNING_PATH, null, task, planning);
        assertThat(json.valueToTree(initial.preview()).at("/linkedMaterials/0/materialId").asText()).isEqualTo(old);
        tx.execute(status -> planner.confirm(owner, initial));
        String fresh = material(owner, "会计分录新版");
        jdbc.update("UPDATE agent_material SET version=2,replaces_id=? WHERE id=?", old, fresh);
        jdbc.update("UPDATE agent_material_segment SET version=2 WHERE material_id=?", fresh);
        jdbc.update("UPDATE agent_material SET status='SUPERSEDED',superseded_by=? WHERE id=?", fresh, old);
        var prepared = planner.prepare(owner, Mode.PATH_UPDATE, null, task, planning);
        assertThat(json.valueToTree(prepared.preview()).at("/linkedMaterials/0/materialId").asText()).isEqualTo(fresh);
        assertThat(json.valueToTree(prepared.preview()).at("/linkedMaterials/0/version").asInt()).isEqualTo(2);
        tx.execute(status -> planner.confirm(owner, prepared));
        var regenerated = planner.prepare(owner, Mode.PATH_UPDATE, null, task, planning);
        assertThat(json.valueToTree(regenerated.preview()).at("/linkedMaterials/0/version").asInt()).isEqualTo(2);
    }

    @Test void contextSurvivesConfirmationSnapshotAndRemovalAndInvalidatesStaleDraft() throws Exception {
        org.mockito.Mockito.when(models.decision(org.mockito.ArgumentMatchers.contains("更新后的画像"),
                org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any(java.time.Duration.class)))
                .thenReturn(json.createObjectNode().put("summary","工作中使用会计知识"));
        String selected=material(owner,"资产增加记借方，负债增加记贷方。");
        var draft=planner.prepare(owner,Mode.PROFILE,null,null,profile(tools.select(owner,List.of(selected))));
        var tx=new TransactionTemplate(transactions);
        var committed=tx.execute(status->planner.confirm(owner,draft));
        String profileId=committed.get("profileId").toString(),taskId=committed.get("taskId").toString();
        assertThat(details.confirmed(owner,profileId)).containsKeys("profileSummary","linkedMaterials","discoveryDetails");
        var snapshot=json.readTree(jdbc.queryForObject("SELECT snapshot_json FROM learning_profile_version WHERE profile_id=? ORDER BY version DESC LIMIT 1",String.class,profileId));
        assertThat(snapshot.path("linkedMaterials").get(0).path("materialId").asText()).isEqualTo(selected);
        var newGoal=planner.prepare(owner,Mode.PROFILE_UPDATE,null,taskId,new Planning("工作中使用会计知识",null,null,null,null,null,null,null));
        assertThat(((Map<?,?>)newGoal.preview().get("discoveryDetails")).containsKey("examScope")).isFalse();
        assertThatThrownBy(()->planner.prepare(owner,Mode.PROFILE_UPDATE,null,taskId,
                new Planning(null,null,null,null,null,null,null,null).withCourseName("英语六级")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("新的学习画像");
        var stale=planner.prepare(owner,Mode.PROFILE_UPDATE,null,taskId,new Planning(null,null,null,null,null,null,List.of("报表"),null));
        jdbc.update("UPDATE agent_material SET checksum=? WHERE id=?","b".repeat(64),selected);
        assertThatThrownBy(()->tx.execute(status->planner.confirm(owner,stale))).isInstanceOf(BusinessException.class).hasMessageContaining("资料已更新");
        var unlinked=new Planning(null,null,null,null,null,null,null,null).withDiscovery(new Discovery(List.of(),Map.of("materials","暂未关联资料"),true,
                new ProfileDialogue(null,null,null,null,List.of(),List.of())));
        var updated=planner.prepare(owner,Mode.PROFILE_UPDATE,null,taskId,unlinked);
        tx.execute(status->planner.confirm(owner,updated));
        assertThat(details.confirmed(owner,profileId).get("linkedMaterials")).asList().isEmpty();
    }
}
