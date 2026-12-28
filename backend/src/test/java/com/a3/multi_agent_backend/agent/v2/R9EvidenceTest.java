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

import java.net.http.*;
import static org.mockito.Mockito.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import java.net.URI;
import java.util.concurrent.*;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties={"server.address=127.0.0.1","agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
@EnabledIfEnvironmentVariable(named="XINGTU_R3_LIVE",matches="isolated")
class R9EvidenceTest {
    @Autowired ProjectStore store;
    @MockitoSpyBean AgentModelClients models;
    @LocalServerPort int port;
    final HttpClient http=HttpClient.newHttpClient();
    String token;
    ObjectNode call(String path,ObjectNode body) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("Content-Type","application/json").header("X-Xingtu-Version","2");
        if(token!=null) request.header("Token",token);
        if(body!=null) request.POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString());
        var result=store.parse(response.body());
        assertEquals(200,result.path("code").asInt(),path+" "+result.path("message").asText());
        return (ObjectNode)result.get("data");
    }
    @Autowired UnitAuthor author;
    @Autowired PracticeSession sessions;
    private void save(String label,ObjectNode trace) throws Exception {
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/r9-"+label+".json"),trace.toString());
    }
    @Test void transferScaleRegression() throws Exception { replay("transfer"); }
    @Test void independentBasisRegression() throws Exception { replay("basis"); }
    @Test void frozenTransfer() throws Exception { replay("frozen"); }
    @Test void correctedTransfer() throws Exception { replay("corrected"); }
    private void replay(String name) throws Exception {
        boolean frozen=name.equals("frozen")||name.equals("corrected");
        String file=frozen?"transfer":name;
        var sample=store.parse(java.nio.file.Files.readString(java.nio.file.Path.of("src/test/resources/r9/"+file+".json")));
        if(frozen) {
            ((ObjectNode)sample.get("key")).set("pointsV1",store.parse(java.nio.file.Files.readString(
                    java.nio.file.Path.of("src/test/resources/r10/transfer-scale.json"))));
            if(name.equals("corrected")) {
                String original=sample.path("submission").asText();
                sample.put("submission",original.substring(0,original.indexOf("两种算法不同的原因"))+
                        "两种算法不同的原因：甲组正负残差相抵，先加后平方会掩盖个别偏差。逐项平方非负，累加时不会互相抵消。乙组全零，两种算法都得零。"+
                        original.substring(original.indexOf("平方和为零的充要条件")));
            }
        }
        try {
            var key=(ObjectNode)sample.get("key");
            sample.put("phase","freeze");
            Rubric.freeze(models,sample.path("question"),key);
            Rubric.validate(key.get("pointsV1"));
            sample.put("phase","grade");
            // Only synthetic replay fixtures record rejected fragments, never a real submission.
            doAnswer(invocation->{
                var response=(com.fasterxml.jackson.databind.JsonNode)invocation.callRealMethod();
                sample.withArray("calls").add(response.deepCopy());
                for(var row:response.path("items")) {
                    String basis=row.path("basis").asText();
                    String issue=LessonChecks.concept(basis);
                    if(issue!=null) sample.withArray("basisIssues").addObject()
                            .put("id",row.path("id").asText()).put("basis",basis).put("issue",issue);
                }
                return response;
            }).when(models).json(eq(AgentModelClients.Role.STAR),anyString(),anyString(),anyList());
            var grade=Rubric.grade(models,sample.get("question"),key,sample.get("submission"));
            sample.set("result",grade);
            assertTrue(grade.path("score").asInt()>0);
            assertEquals(name.equals("corrected"),grade.path("correct").asBoolean());
            if(frozen) {
                assertEquals(20,grade.path("maxScore").asInt());
                for(var item:grade.path("criteria"))
                    assertEquals(name.equals("corrected")||!"p9".equals(item.path("id").asText()),item.path("met").asBoolean(),item.toString());
            }
            assertEquals(grade.path("rawScore").asInt()*100/grade.path("maxScore").asInt(),grade.path("score").asInt());
            sample.put("phase","done");
        } catch(com.a3.multi_agent_backend.common.BusinessException ex) {
            if(ex.getData()!=null) sample.put("rejectedPhase",String.valueOf(ex.getData().get("phase")));
            sample.put("rejection",Rubric.reason(ex));throw ex;
        } finally {save(name,sample);}
    }
    @Test void history() throws Exception {
        var sample=store.parse(java.nio.file.Files.readString(java.nio.file.Path.of("src/test/resources/r9/history.json")));
        try {
            var q=(ObjectNode)sample.get("question");
            var key=(ObjectNode)sample.get("key");
            sample.put("phase","freeze");
            Rubric.freeze(models,q,key);
            sample.put("phase","grade");
            var grade=Rubric.grade(models,q,key,sample.get("submission"));
            sample.set("result",grade);
            assertEquals(100,grade.path("score").asInt());
            sample.put("phase","http");
            // One controlled provider refusal. Only the locked regrade uses the live judge.
            doReturn(obj().put("uncertain",true)).doCallRealMethod().when(models)
                    .json(eq(AgentModelClients.Role.STAR),anyString(),anyString(),anyList());
            submit(sample,q,key,sample.get("submission").asText(),null);
            sample.put("phase","done");
        } catch(com.a3.multi_agent_backend.common.BusinessException ex) {
            if(ex.getData()!=null) sample.put("rejectedPhase",String.valueOf(ex.getData().get("phase")));
            sample.put("rejection",Rubric.reason(ex));throw ex;
        } finally { save("history",sample); }
    }
    @Test void repairWithFrozenScore() throws Exception {
        var q=obj().put("questionType","short").put("prompt","残差平方和为零的充要条件是什么？说明原因。");
        var key=obj().put("expectedAnswer","每一项残差为零。各项平方非负，有非零项就有正贡献。");
        key.putObject("pointsV1").put("total",5).putArray("items").addObject().put("id","p1").put("max",5)
                .put("criterion","说明全零条件，给出平方非负与非零项贡献正值的理由");
        var initial=RubricTest.mark(5,5);
        ((ObjectNode)initial.at("/items/0")).put("basis","只要有一个残差为零，平方和就为零。");
        var sample=obj().put("submission","必须每项残差均为零。平方非负，只要有一个残差不为零其平方为正，平方和就大于零。");
        sample.set("injected",initial.deepCopy());
        sample.set("key",key.deepCopy());
        doReturn(initial).doAnswer(invocation->{
            var response=(com.fasterxml.jackson.databind.JsonNode)invocation.callRealMethod();
            sample.withArray("calls").add(response.deepCopy());
            return response;
        }).when(models).json(eq(AgentModelClients.Role.STAR),anyString(),anyString(),anyList());
        try {
            var result=Rubric.grade(models,q,key,sample.get("submission"));
            sample.set("result",result);
            assertEquals(100,result.path("score").asInt());
            assertEquals(sample.get("key"),key);
            assertNotEquals(sample.at("/injected/items/0/basis"),result.at("/criteria/0/basis"));
        } catch(com.a3.multi_agent_backend.common.BusinessException ex) {
            sample.put("rejection",Rubric.reason(ex));
            throw ex;
        } finally {save("repair",sample);}
    }
    @Test void grammar() throws Exception {
        String uid=id(),goal="在现代汉语例句中辨认主语和谓语，并解释判断依据";
        var project=obj().put("title","现代汉语");
        project.putObject("facts").put("level","入门");
        project.putObject("mastery");
        project.putObject("plan").putArray("days").addObject().put("dayId",id()).putArray("units").addObject()
                .put("unitId",uid).put("minutes",20).put("title",goal).put("objective",goal).put("criterion",goal).putArray("nodeIds").add(id());
        var sample=obj().put("goal",goal);
        try {
            var lesson=author.write(author.inputs(project,uid),(n,error)->sample.withArray("rejected").add(error));
            sample.set("lesson",lesson);
            assertTrue(lesson.toString().contains("谓语"));
        } finally {save("grammar",sample);}
    }
    @Test void trajectories() throws Exception {
        String[] errors={"第一行高估，第二行低估。平方和为25。只有每行都准确时才为零。",
                "第一行低估，第二行高估。先加再平方，得到1，故平方和为1。只有每行都准确时才为零。",
                "第一行低估，第二行高估。平方和为25。只要一行准确，平方和就是零。"};
        int i=0;
        for(var focus:java.util.List.of(ResidualFocus.DIRECTION,ResidualFocus.ORDER,ResidualFocus.ZERO)) {
            var sample=obj().put("case",focus.name());
            try {
                var q=sample.putObject("question").put("questionType","short")
                        .put("prompt","每行依次是实际与预测：(43,39)、(51,54)。分别判断预测方向，求残差平方和，说明平方和为零的充要条件。");
                var key=sample.putObject("key").put("expectedAnswer","第一行低估，第二行高估，平方和为25。当且仅当所有残差为零。");
                var items=key.putObject("pointsV1").put("total",3).putArray("items");
                items.addObject().put("id","p1").put("criterion","残差方向：依次为低估、高估").put("max",1);
                items.addObject().put("id","p2").put("criterion","残差平方和为25，不能先加再平方").put("max",1);
                items.addObject().put("id","p3").put("criterion","残差零边界：必须每行都准确").put("max",1);
                sample.put("submission",errors[i]);
                if(focus==ResidualFocus.ORDER)
                    doReturn(obj().put("uncertain",true)).doCallRealMethod().when(models)
                            .json(eq(AgentModelClients.Role.STAR),anyString(),anyString(),anyList());
                submit(sample,q,key,errors[i++],focus);
            } finally { save(focus.name(),sample); }
        }
    }
    private void submit(ObjectNode trace,ObjectNode q,ObjectNode key,String text,ResidualFocus focus) throws Exception {
        assertEquals("xingtu_be14",store.db.queryForObject("select database()",String.class));
        token=null;
        var login=obj().put("mobile","139"+ThreadLocalRandom.current().nextInt(10000000,99999999)).put("password","Xt7"+id().substring(0,9));
        call("/user/register",login.deepCopy().put("confirmPassword",login.path("password").asText()));
        var account=call("/user/login",login);
        token=account.path("token").asText();
        String user=required(account,"userId"),iid=id(),did=id(),uid=id(),next=id(),nid=id(),node=id();
        String title=focus==null?"史料分类":"残差分析";
        String pid=required(store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("title",title).put("timezone","Asia/Shanghai").put("planRev",1);
            p.putObject("facts").put("level","入门");
            var days=p.putObject("plan").putArray("days");
            var day=days.addObject().put("dayId",did).put("date",java.time.LocalDate.now().toString()).put("status","COMPLETED");
            day.putObject("assessment").put("status","IN_PROGRESS").put("practiceId",iid);
            day.putArray("units").addObject().put("unitId",uid).put("status","COMPLETED").put("title",title).putArray("nodeIds").add(node);
            var tomorrow=days.addObject().put("dayId",next).put("date",java.time.LocalDate.now().plusDays(1).toString()).put("reviewMinutes",3);
            tomorrow.putObject("assessment").put("status","PENDING");
            var units=tomorrow.putArray("units");
            units.addObject().put("unitId",id()).put("title",title).put("objective",title).put("minutes",18).put("status","NOT_STARTED");
            String goal=focus==null?title:"比较残差平方和与残差和的平方，解释正负抵消并验证全零边界";
            units.addObject().put("unitId",nid).put("minutes",18).put("title",goal).put("objective",goal).put("criterion",goal)
                    .put("status","NOT_STARTED").putArray("nodeIds").add(node);
            return obj();
        }),"projectId");
        int order=0;
        for(var unit:store.read(user,pid,false).at("/plan/days/1/units"))
            store.db.update("insert into study_unit values(?,?,?,?,?,?)",required(unit,"unitId"),pid,next,1,++order,unit.toString());
        var paper=obj().put("practiceId",iid).put("scope","daily").put("dayId",did).put("projectId",pid);
        paper.putArray("questions").add(q.deepCopy().put("questionId",id()).put("nodeId",node).put("unitId",uid));
        store.db.update("insert into practice_instance values(?,?,?,?,?,?,?,?,?)",iid,pid,user,null,id(),hash(paper),
                paper.toString(),obj().arrayNode().add(key).toString(),obj().put("state","IN_PROGRESS").put("revision",1).put("hints",0).toString());
        var req=obj().put("requestId",id());
        req.putArray("answers").add(text);
        String root="/v2/practices/"+iid;
        for(int attempt=0;attempt<3;attempt++) {
            trace.withArray("requests").add(req);
            var response=call(root+"/submit",req);
            trace.withArray("receipts").add(response);
            var state=sessions.read(user,iid).state();
            assertEquals(text,state.at("/answers/0").asText());
            int count=store.db.queryForObject("select count(*) from mastery_evidence where instance_id=?",Integer.class,iid);
            trace.withArray("masteryRows").add(count);
            if((focus==null||focus==ResidualFocus.ORDER)&&attempt==0) assertEquals("REVIEW_PENDING",state.path("gradingStatus").asText());
            if(state.has("gradingStatus")) {
                assertEquals(0,count);
                trace.set("pendingRead",call(root,null));
                assertEquals("REVIEW_PENDING",trace.at("/pendingRead/gradingStatus").asText());
                assertFalse(state.has("result"));
                req=obj().put("requestId",id()).put("practiceRevision",state.path("revision").asInt());
                continue;
            }
            assertEquals(1,count);
            trace.set("duplicateReceipt",call(root+"/submit",req));
            assertEquals(1,store.db.queryForObject("select count(*) from mastery_evidence where instance_id=?",Integer.class,iid));
            trace.set("read",call(root,null));
            assertEquals(focus==null?100:66,state.at("/result/score").asInt());
            var project=store.read(user,pid,false);
            var tomorrow=project.at("/plan/days/1");
            trace.set("next",tomorrow);
            trace.set("nextHttp",call("/v2/days/"+next,null));
            assertEquals(tomorrow.path("shortReview"),trace.at("/nextHttp/shortReview"));
            assertEquals(focus!=null,tomorrow.has("shortReview"));
            if(focus!=null) {
                assertTrue(tomorrow.toString().contains(focus.review));
                var input=author.inputs(project,nid);
                trace.set("recentErrors",input.get("recentErrors"));
                assertEquals(focus,ResidualFocus.latest(input.path("recentErrors")));
                var lesson=author.write(input,(n,error)->trace.withArray("rejected").add(error));
                trace.set("lesson",lesson);
                assertTrue(lesson.toString().contains(focus.task));
            }
            return;
        }
        fail("review exhausted");
    }
}
