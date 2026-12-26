package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.fasterxml.jackson.databind.node.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE", matches="isolated")
class RubricLiveTest {
    @Autowired ProjectStore store;
    @Autowired PracticeSession sessions;
    @Autowired AgentModelClients models;
    @Autowired ProjectRecords records;
    static final String[] prompts={"小树把10根小棒分给两只小筐：左筐放7根，右筐放剩下的小棒。请你写出右筐有几根，画出表示两筐小棒数量的○（左边画7个○，右边画对应个数的○），并用一句话说明：10根小棒装满十位后，十位上的1是怎样来的。",
        "小林的组成图只画了一半：左边有6个○，右边画了□个空圈，十位旁还没写说明。请把10拆成6和几，把右边应画的○补出来，写出完整的组成算式，并用一句话说明十位上的1是怎样来的。",
        "用「|」表示小棒：左边画9根，右边画6根。从6根中圈出若干根，与9根凑成10根并画一个圈，圈内正好10根。写出圈外还剩几根，并标出「满十进一」。",
        "请用「看大数、拆小数、凑成十、再加剩数」四步，写清7加6的计算过程；再写两句理由，分别说明为什么这样拆小数，以及为什么要把数凑成十。四步和两句理由都要写出来。",
        "小店用现金买入货架。分别说明货架和现金所属会计要素及变动方向。",
        "Python 中 n=-7，写出 n%2 和 n%2==0 的值。"};
    static final String[] answers={"右筐有4根。左边○○○○○○○，右边○○○○，十位的1是因为一共11根。",
        "右边补○○○○。左○○○○○○，右○○○○，6+4=10。10个一合成1个十，满十进一，所以十位写1。",
        "左边 |||||||||，右边 ||||||。从右边取1根，圈为（||||||||| |）满十进一，圈内10根，圈外 ||||| 还剩5根，共15根。",
        "看大数7，拆小数6=3+3，凑成十7+3=10，再加剩数10+3=13。理由一，7还差3到10，所以从6中拆出3，剩3。理由二，凑十能把10个一换成1个十，便于直接加余数而不改变总量。"};
    static final String[] expected={"右3，左七个圆右三个圆，十个一组成一个十","右边四个圆，6+4=10，满十进一",
        "左9根右6根，左9加右1圈成10根，剩5，标明满十进一","拆6为3和3，7+3=10，10+3=13，说明补足十及简化计算",
        "货架资产增加，现金资产减少","1，False"};
    static final String[][] criteria={{"右筐3根","画左7右3","说明满十进一"},{"补画4个圆","6与4合成10的等式，等价算式可接受","说明十个一组成一个十"},
        {"画9根和6根并圈9加1","圈外剩5","标满十进一","圈内外清晰"},
        {"四步完整","拆6成3和3","两句理由说明拆分与凑十","结果13"},
        {"货架是资产且增加","现金是资产且减少"},{"余数1","比较为False"}};
    static final int[][] weights={{1,1,1},{2,1,2},{4,3,2,1},{4,1,2,1},{1,1},{1,1}};
    String user=id(),pid;
    void init() {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        assertTrue(models.configured(AgentModelClients.Role.STAR));
        pid=required(store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("planRev",1);
            var days=p.putObject("plan").putArray("days");
            var d=days.addObject().put("dayId","d").put("title","原题复测").put("date","2026-12-21").put("status","COMPLETED");
            d.putObject("assessment").put("status","PENDING");
            var units=d.putArray("units");
            for(int i=1;i<=5;i++) units.addObject().put("title","技能"+i).put("unitId","u"+i).putArray("nodeIds").add("n"+i);
            days.addObject().put("dayId","next").put("reviewMinutes",2).putObject("assessment").put("status","PENDING");
            return obj();
        }),"projectId");
    }
    String seed(int... indices) {
        String iid=id();
        boolean exam=indices.length>1;
        String unit="u"+Math.max(1,indices[0]);
        var paper=obj().put("practiceId",iid).put("scope",exam?"daily":"unit").put("dayId","d");
        if(!exam) paper.put("unitId",unit);
        var items=paper.putArray("questions");
        var keys=obj().arrayNode();
        for(int i:indices) {
            int node=Math.max(1,i);
            items.addObject().put("questionId",id()).put("nodeId","n"+node).put("unitId","u"+node)
                .put("questionType","short").put("prompt",prompts[i]);
            var key=keys.addObject().put("expectedAnswer",expected[i]).put("explanation",expected[i]);
            key.putArray("hints").add("先想7和几合成10");
            var scale=key.putObject("pointsV1").put("total",java.util.Arrays.stream(weights[i]).sum());
            var list=scale.putArray("items");
            for(int k=0;k<weights[i].length;k++)
                list.addObject().put("id","p"+(k+1)).put("criterion",criteria[i][k]).put("max",weights[i][k]);
            Rubric.validate(scale);
        }
        store.db.update("insert into practice_instance values(?,?,?,?,?,?,?,?,?)",iid,pid,user,exam?null:unit,id(),hash(paper),
            paper.toString(),keys.toString(),obj().put("state","IN_PROGRESS").put("revision",1).put("hints",0).toString());
        return iid;
    }
    void log(String tag,ObjectNode data) throws Exception {
        var file=java.nio.file.Path.of("target","r3-live.jsonl");
        java.nio.file.Files.writeString(file,store.json.writeValueAsString(obj().put("label",tag).set("data",data))
            .replaceAll("[a-f0-9]{32,}","ID")+"\n",java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
    }
    ObjectNode submit(String tag,String iid,String... values) throws Exception {
        var body=obj().put("requestId",id());
        var a=body.putArray("answers");
        for(var v:values) a.add(v);
        for(int i=0;i<3;i++) {
            var result=sessions.operate(user,iid,"submit",body);
            assertEquals(result,sessions.operate(user,iid,"submit",body.deepCopy()));
            var read=sessions.read(user,iid).state();
            assertEquals(a,read.get("answers"));
            int evidence=store.db.queryForObject("select count(*) from mastery_evidence where instance_id=?",Integer.class,iid);
            assertEquals("GRADED".equals(read.path("state").asText())?a.size():0,evidence);
            log(tag+"-"+i,read.deepCopy().put("evidenceRows",evidence));
            if("GRADED".equals(read.path("state").asText())) return (ObjectNode)read.get("result");
            assertEquals(0,store.db.queryForObject("select count(*) from mastery_evidence where instance_id=?",Integer.class,iid));
            body=obj().put("requestId",id()).put("practiceRevision",read.get("revision").asInt());
        }
        throw new AssertionError("pending "+tag);
    }
    @Test void original() throws Exception {
        init();
        String first=seed(0);
        sessions.operate(user,first,"hints",obj().put("requestId",id()));
        assertEquals(0,submit("guided",first,answers[0]).get("score").asInt());
        var paper=submit("daily",seed(1,2,3),answers[1],answers[2],answers[3]);
        assertEquals(100,paper.get("score").asInt());
        var report=records.report(user,store.read(user,pid,false),"day","d",null);
        log("report",report);
        assertEquals(4,report.get("evidence").size());
        assertEquals(1,store.db.queryForObject("select count(*) from record_link where project_id=? and record_type='mistake' and archived=false",Integer.class,pid));
        assertEquals(1,report.get("adjustments").size());
    }
    @Test void otherSubjects() throws Exception {
        init();
        String[][] samples={{"货架是资产，增加；现金是资产，减少","货架是资产，增加；现金属负债，增加","货架是负债，减少；现金是权益，增加"},
                            {"余数为1，比较结果为False","余数1，比较结果True","余数0，比较结果True"}};
        for(int i=0;i<2;i++) for(int k=0;k<3;k++)
            assertEquals(100-50*k,submit((i==0?"accounting":"python")+k,seed(i+4),samples[i][k]).get("score").asInt());
    }
    @Test void verifyAccountingObjects() throws Exception {
        init();
        String[][] cases={
            {"文具店只下了订单，约定送达验收后付款，现有应付货款吗？","已形成负债，以后要付款。"},
            {"文具店赊购作业本，已验收入库准备销售。作业本本身属于什么要素？","作业本属于负债，因为月底要付款。"},
            {"文具店赊购作业本，已验收入库准备销售。作业本和未付货款各属于什么要素？","作业本是文具店控制的待售存货，属于资产。尚欠的货款是当前付款义务，属于负债。"}
        };
        for(int i=0;i<cases.length;i++) {
            var q=obj().put("prompt",cases[i][0]).put("questionType","short");
            var key=obj().put("expectedAnswer",cases[i][1]).put("explanation",cases[i][1]);
            var issue=PracticeSession.accountingIssue(models,q,key);
            log("accountingAudit"+i,obj().put("issue",issue));
            assertEquals(i==2,issue==null);
        }
    }
    @Test void conflictingDayHeading() throws Exception {
        init();
        var day=obj().put("title","破十法：从十几里先减十再合并剩余")
                .put("objective","十几拆成十和几，先算十减减数，再与剩余的几合并");
        var unit=day.putArray("units").addObject().put("title","拆出十与剩余合并").put("minutes",12)
                .put("objective","掌握破十法").put("criterion","拆分、算式与理由一致，独立核验结果");
        unit.putArray("activities").add("星图用字符图示范拆出十，用十减减数，再加余下的几。给新题独立写图式和理由，然后展开逐项核对。");
        var issue=SelfStudy.auditDay(models,obj(),day);
        log("dayAudit",obj().put("issue",issue));
        assertNotNull(issue);
    }
    @Test void legacyCorrection() throws Exception {
        init();
        // Seed only the isolated test account with the original inconsistent persisted result.
        String iid=seed(1,2,3);
        var instance=sessions.read(user,iid);
        var q=instance.paper().get("questions");
        var state=instance.state().put("state","GRADED").put("revision",2);
        state.putArray("answers").add(answers[1]).add(answers[2]).add(answers[3]);
        var result=state.putObject("result").put("score",68).put("practiceRevision",2);
        var marks=result.putArray("results");
        String qid=q.get(0).get("questionId").asText();
        for(int i=0;i<3;i++) marks.addObject().put("questionId",q.get(i).get("questionId").asText())
                .put("correct",i!=0).put("score",i==0?5:100).put("errorType","无");
        ((ObjectNode)marks.get(0)).put("feedback","补画正确2分，算式正确1分，说明正确2分");
        var oldKey=(ObjectNode)instance.keys().get(0);
        oldKey.remove("pointsV1");
        oldKey.put("rubric","补画4个圆2分，6加4等于10的等价算式1分，解释满十进一2分");
        store.mutate(user,"attempt.submit",obj().put("requestId",id()).put("projectId",pid),1,p->{
            store.db.update("update practice_instance set state_json=?,grading=? where id=? and owner_id=?",
                    state.toString(),instance.keys().toString(),iid,user);
            store.db.update("insert into attempt_event values(?,1,?,utc_timestamp(6))",iid,obj().put("kind","submit").set("state",state).toString());
            var day=StudyEvents.day(p,"d");
            day.putObject("assessment").put("status","GRADED").put("practiceId",iid);
            for(int k=1;k<=3;k++) {
                var entry=obj().put("instance",iid).put("correct",k!=1).put("date","2026-12-21").put("hints",0);
                store.db.update("insert into mastery_evidence values(?,?,?,?,?)",pid,"n"+k,iid,2,entry.toString());
                if(k==1) {
                    String mistake=id();
                    store.db.update("insert into mistake_record(mistake_id,user_id,record_date,knowledge_point,error_point,question,analysis,source_type,source_answer_id) values(?,?,'2026-12-21','技能1','无',?,'错误旧判','agent',?)",
                            mistake,user,prompts[1],qid);
                    store.db.update("insert into record_link(record_type,record_id,project_id,day_id,node_id,source_ref,due_on) values('mistake',?,?,'d','n1',?,'2026-12-22')",
                            mistake,pid,entry.toString());
                }
            }
            p.putObject("mastery").put("n1","REVIEW");
            Adjustments.scheduleReview(p,day,obj(),java.util.List.of("技能1"));
            return obj();
        });
        var appeal=obj().put("requestId",id()).put("questionId",qid).put("practiceRevision",2).put("reason","逐项满分却按五分计入百分制，请复核。");
        ObjectNode fixed=null;
        for(int k=0;k<3;k++) {
            try { fixed=sessions.operate(user,iid,"appeal",appeal); break; }
            catch(com.a3.multi_agent_backend.common.BusinessException conflict) {
                log("appeal-deferred",obj().put("code",conflict.getCode()).put("reason",conflict.getMessage()));
                assertEquals(68,sessions.read(user,iid).state().at("/result/score").asInt());
                if(k==2) throw conflict;
            }
        }
        assertEquals(fixed,sessions.operate(user,iid,"appeal",appeal.deepCopy()));
        assertEquals(100,sessions.read(user,iid).state().at("/result/score").asInt());
        var current=store.read(user,pid,false);
        var report=records.report(user,current,"day","d",null);
        log("corrected",report);
        log("appeal",fixed);
        assertEquals(3,report.get("evidence").size());
        assertTrue(report.get("records").isEmpty());
        assertEquals("EXPOSED",current.at("/mastery/n1").asText());
        assertTrue(report.get("adjustments").isEmpty());
        assertFalse(StudyEvents.day(current,"next").has("shortReview"));
        assertEquals(68,store.db.queryForObject("select payload->>'$.state.result.score' from attempt_event where instance_id=? and seq=1",Integer.class,iid));
        assertEquals(4,store.db.queryForObject("select count(*) from mastery_evidence where project_id=?",Integer.class,pid));
        assertEquals(0,store.db.queryForObject("select count(*) from record_link where project_id=? and record_type='mistake' and archived=false",Integer.class,pid));
    }
}
