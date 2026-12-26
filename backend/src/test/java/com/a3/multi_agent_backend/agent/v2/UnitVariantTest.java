package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import static com.a3.multi_agent_backend.agent.AgentModelClients.Role.STAR;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
class UnitVariantTest {
    @Autowired ProjectStore store;
    @Test void typographyCannotDisguiseAnOldQuestion() {
        assertEquals(PracticeSession.normalizePrompt("求 x−１"),PracticeSession.normalizePrompt("求　x-1"));
        assertNotEquals(PracticeSession.normalizePrompt("x²"),PracticeSession.normalizePrompt("x2"));
        assertNotEquals(PracticeSession.normalizePrompt("-x"),PracticeSession.normalizePrompt("x"));
    }

    @Autowired PracticeSession practices;
    @Autowired ProjectController controller;

    private void capture(String user,String iid,String step,int revision) {
        try {
            ThreadLocalUtil.set(Map.of("id",user));
            var response=controller.practice(iid);
            var data=(ObjectNode)response.getData();
            assertEquals(revision,data.path("practiceRevision").asInt());
            assertFalse(data.has("grading"));
            if("IN_PROGRESS".equals(data.path("state").asText())) {
                assertEquals("REVIEW_PENDING",data.path("gradingStatus").asText());
                assertTrue(data.path("canRetry").isBoolean());
                assertEquals(revision<4,data.path("canRetry").asBoolean());
                assertFalse(data.has("result"));
            }
            java.nio.file.Files.writeString(java.nio.file.Path.of("target","r4-"+step+".json"),
                store.json.writeValueAsString(response).replaceAll("[a-f0-9]{32,}","ID"));
            ThreadLocalUtil.set(Map.of("id",id()));
            assertThrows(BusinessException.class,()->controller.practice(iid));
        } catch(java.io.IOException e) {throw new AssertionError(e);}
        finally {ThreadLocalUtil.remove();}
    }
    @Autowired ProjectWorkflow workflow;
    @MockitoBean AgentModelClients client;
    @Test void uncertainSignCannotAffectMastery() {
        var user=id();
        var r=store.mutate(user,"chat",obj().put("requestId",id()),0,state->{
            state.put("status","ACTIVE");
            var day=state.putObject("plan").putArray("days").addObject().put("dayId","d");
            day.putObject("assessment").put("scope","daily").put("status","PENDING");
            day.putArray("units").addObject().put("title","残差").put("unitId","u").putArray("nodeIds").add("n");
            return obj();
        });
        var pid=required(r,"projectId");
        var iid=id();
        var paper=obj().put("practiceId",iid).put("unitId","u").put("scope","unit").put("dayId","d");
        paper.putArray("questions").addObject().put("questionId",id()).put("questionType","numeric")
                .put("prompt","10 减 12").put("nodeId","n").put("unitId","u");
        var keys=obj().putArray("keys");
        keys.addObject().put("expectedAnswer",-2).put("explanation","10-12=-2");
        store.db.update("insert into practice_instance values(?,?,?,?,?,?,?,?,?)",iid,pid,user,"u",id(),hash(paper),
                paper.toString(),keys.toString(),obj().put("state","IN_PROGRESS").put("revision",1).put("hints",0).toString());
        String source=id(),rev=hash(obj().put("file",source));
        store.db.update("""
                insert into agent_material(id,user_id,file_name,file_ext,byte_size,checksum,title,status,page_count)
                values(?,?,'scan.png','png',123,?,'scan','FAILED',1)
                """,source,user,rev);
        var data=obj();
        data.putArray("regions").addObject().put("text","2").putObject("cropCandidate").put("text","−2");
        store.db.update("insert into material_page values(?,?,1,'OCR','REVIEW',?)",source,rev,data.toString());
        var input=obj().put("requestId",id()).put("revision",1);
        input.putArray("attachmentIds").add(source);
        var failure=assertThrows(BusinessException.class,()->practices.operate(user,iid,"submit",input));
        assertEquals(true,failure.getData().get("reviewRequired"));
        assertEquals(0,store.db.queryForObject("select count(*) from mastery_evidence where project_id=?",Integer.class,pid));
        assertEquals(0,store.db.queryForObject("select count(*) from mistake_record where user_id=?",Integer.class,user));
        assertEquals(1,practices.read(user,iid).state().get("revision").asInt());
        store.db.update("update agent_material set status='READY' where id=?",source);
        store.db.update("update material_page set state='READY',regions=json_set(regions,'$.regions[0].text','−2') where material_id=?",source);
        var preview=assertThrows(BusinessException.class,()->practices.operate(user,iid,"submit",input));
        var review=(ObjectNode)preview.getData().get("preview");
        assertEquals("−2",review.at("/pages/0/regions/0/text").asText());
        input.put("attachmentHash",required(review,"attachmentHash")).put("answer","−2");
        store.db.update("update agent_material set user_id=? where id=?",id(),source);
        assertEquals(404,assertThrows(BusinessException.class,()->practices.operate(user,iid,"submit",input)).getCode());
        store.db.update("update agent_material set user_id=? where id=?",user,source);
        var marked=practices.operate(user,iid,"submit",input);
        assertEquals(100,marked.get("score").asInt());
        assertEquals(1,store.db.queryForObject("select count(*) from mastery_evidence where project_id=?",Integer.class,pid));
    }

    @Test void appealKeepsOriginalAndReprojectsOnlyAfterAgreement() {
        String user=id(),iid=id(),qid=id();
        var created=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE");
            var d=p.putObject("plan").putArray("days").addObject().put("dayId","d");
            d.putArray("units").addObject().put("unitId","u").put("title","残差");
            return obj();
        });
        String pid=required(created,"projectId");
        var paper=obj().put("practiceId",iid).put("unitId","u").put("scope","unit").put("dayId","d");
        paper.putArray("questions").addObject().put("questionId",qid).put("questionType","fill")
                .put("unitId","u").put("nodeId","n").put("prompt","残差的英文是什么？");
        var keys=obj().putArray("keys");
        keys.addObject().put("explanation","同义表达").putArray("expectedAnswer").add("residual");
        store.db.update("insert into practice_instance values(?,?,?,?,?,?,?,?,?)",iid,pid,user,"u",id(),hash(paper),
                paper.toString(),keys.toString(),obj().put("state","IN_PROGRESS").put("revision",1).put("hints",0).toString());
        var submission=obj().put("requestId",id());
        submission.putArray("answer").add("Residual");
        assertEquals(0,practices.operate(user,iid,"submit",submission).path("score").asInt());
        var appeal=obj().put("requestId",id()).put("practiceRevision",2).put("questionId",qid).put("reason","大小写不改变含义");
        var accept=obj().put("disposition","ACCEPT").put("cause","GRADING").put("feedback","仅大小写不同，原答正确");
        var keep=obj().put("disposition","KEEP").put("cause","USER").put("feedback","不同");
        when(client.json(eq(STAR),anyString(),anyString(),anyList())).thenReturn(keep,accept,accept,accept);
        assertThrows(BusinessException.class,()->practices.operate(id(),iid,"appeal",appeal.deepCopy()));
        assertThrows(BusinessException.class,()->practices.operate(user,iid,"appeal",appeal.deepCopy().put("answer","修改")));
        assertThrows(BusinessException.class,()->practices.operate(user,iid,"appeal",appeal));
        assertEquals(2,practices.read(user,iid).state().get("revision").asInt());
        var updated=practices.operate(user,iid,"appeal",appeal);
        assertEquals(updated,practices.operate(user,iid,"appeal",appeal));
        assertEquals(100,updated.at("/result/score").asInt());
        assertEquals("EXPOSED",store.read(user,pid,false).at("/mastery/n").asText());
        assertEquals(2,store.db.queryForObject("select count(*) from mastery_evidence where project_id=?",Integer.class,pid));
        assertEquals(0,store.db.queryForObject("select payload->>'$.state.result.score' from attempt_event where instance_id=? and seq=1",Integer.class,iid));
        assertEquals(1,store.db.queryForObject("select count(*) from record_link where project_id=? and archived=true",Integer.class,pid));
    }

    @Test void noPublicationWhenBlindSolverFindsMissingConditions() {
        String user=id();
        var project=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE").put("title","回归分析");
            var day=p.putObject("plan").putArray("days").addObject().put("dayId","d");
            day.putArray("units").addObject().put("unitId","u").putArray("nodeIds").add("n");
            return obj();
        });
        var pid=required(project,"projectId");
        when(client.json(eq(STAR),anyString(),anyString(),anyList())).thenAnswer(call->{
            String prompt=call.getArgument(1);
            if(prompt.contains("盲解员")) {
                assertFalse(call.<String>getArgument(2).contains("expectedAnswer"));
                return obj().put("solvable",false).put("work","无法由总和推出单个分量");
            }
            if(prompt.contains("approved")) fail("不可解的题不应交给审批");
            var q=obj().put("questionType","numeric").put("prompt","已知残差和为零，求第五个残差");
            q.putObject("grading").put("expectedAnswer",0).put("explanation","错误推导").putArray("hints").add("一").add("二").add("三");
            return q;
        });
        var request=obj().put("requestId",id()).put("projectId",pid).put("unitId","u").put("dayId","d").put("scope","unit");
        assertEquals(422,assertThrows(BusinessException.class,()->practices.create(user,request)).getCode());
        assertEquals(0,store.db.queryForObject("select count(*) from practice_instance where project_id=?",Integer.class,pid));
        assertEquals(1,store.read(user,pid,false).get("version").asInt());
    }

    @Test void replayAndExam() {
        var user=id();
        var r=store.mutate(user,"chat",obj().put("requestId",id()),0,state->{
            state.put("status","ACTIVE");
            var day=state.putObject("plan").putArray("days").addObject().put("dayId","d");
            day.putObject("assessment").put("scope","final").put("status","PENDING");
            var units=day.putArray("units");
            for(int i=1;i<=2;i++) units.addObject().put("title","unit"+i).put("unitId","u"+i).putArray("nodeIds").add("n"+i);
            return obj();
        });
        var pid=required(r,"projectId");
        var base=obj().put("projectId",pid).put("dayId","d").put("scope","unit");
        var malformed=new java.util.concurrent.atomic.AtomicInteger(2);
        var seq=new java.util.concurrent.atomic.AtomicInteger();
        when(client.json(eq(STAR),anyString(),anyString(),anyList())).thenAnswer(invocation->{
            String prompt=invocation.getArgument(1);
            if(prompt.contains("盲解员")) {
                assertFalse(invocation.<String>getArgument(2).contains("expectedAnswer"));
                return obj().put("solvable",true).put("answer",-2).put("work","独立复算");
            }
            if(prompt.contains("approved")) {
                var approval=obj().put("approved",true).put("reason","答案一致");
                approval.putArray("issues");
                return approval;
            }
            if(malformed.getAndDecrement()>0)
                throw new BusinessException(502,"格式损坏",Map.of("stage","invalidJson"));
            var q=obj().put("prompt","计算"+seq.incrementAndGet()).put("questionType","numeric");
            q.putObject("grading").put("expectedAnswer",-2).put("explanation","解析").putArray("hints").add("原理").add("步骤").add("示例");
            return q;
        });
        Set<String> seen=new HashSet<>();
        String priorId=null;
        for(int i=0;i<7;i++) {
            String uid=i==0?"u1":"u2";
            var input=base.deepCopy().put("requestId",id()).put("unitId",uid);
            if(i==0) {
                assertThrows(BusinessException.class,()->practices.create(user,input.deepCopy().put("requestId",id()).put("difficulty","unknown")));
                var foreign=input.deepCopy().put("requestId",id());
                foreign.putArray("exclude").add(id());
                assertThrows(BusinessException.class,()->practices.create(user,foreign));
            }
            if(i==1) input.put("intent","transfer");
            if(i>=2) input.put("questionType","numeric").put("difficulty","medium").putArray("exclude").add(priorId);
            var q=practices.create(user,input);
            priorId=required(q,"practiceId");
            if(i>=2) {
                assertEquals("medium",q.path("difficulty").asText());
                assertEquals("numeric",q.at("/questions/0/questionType").asText());
            }
            assertEquals(uid,q.get("unitId").asText());
            assertEquals(q,practices.create(user,input));
            assertTrue(seen.add(q.get("prompt").asText()));
            String iid=required(q,"practiceId");
            assertThrows(BusinessException.class,()->practices.read(id(),iid));
            if(i==1) {
                practices.operate(user,iid,"submit",obj().put("requestId",id()).put("answer","−2"));
                assertEquals("EXPOSED",store.read(user,pid,false).at("/mastery/n2").asText());
            }
            if(i==0) {
                for(int level=1;level<=3;level++) {
                    var hint=practices.operate(user,iid,"hints",obj().put("requestId",id()));
                    assertEquals(level,hint.get("level").asInt());
                    assertFalse(hint.get("answerViewed").asBoolean());
                }
                assertThrows(BusinessException.class,()->practices.operate(user,iid,"hints",obj().put("requestId",id())));
                var show=obj().put("level",4).put("requestId",id());
                var explanation=practices.operate(user,iid,"hints",show);
                assertEquals("解析",explanation.path("text").asText());
                assertTrue(explanation.get("answerViewed").asBoolean());
                assertEquals(explanation,practices.operate(user,iid,"hints",show));
                assertTrue(practices.read(user,iid).state().path("answerViewed").asBoolean());
                var answer=obj().put("answer","−2").put("requestId",id());
                var marked=practices.operate(user,iid,"submit",answer);
                assertTrue(marked.get("correct").asBoolean());
                assertEquals(marked,practices.operate(user,iid,"submit",answer));
                assertEquals("GUIDED",store.read(user,pid,false).at("/mastery/n1").asText());
            }
        }
        // A generic approval alone cannot certify a transfer exercise against existing work.
        int count=store.db.queryForObject("select count(*) from practice_instance where project_id=?",Integer.class,pid);
        var transfer=base.deepCopy().put("requestId",id()).put("unitId","u2").put("intent","transfer");
        assertEquals(422,assertThrows(BusinessException.class,()->practices.create(user,transfer)).getCode());
        assertEquals(count,store.db.queryForObject("select count(*) from practice_instance where project_id=?",Integer.class,pid));
        var exam=practices.create(user,base.deepCopy().put("scope","day").put("requestId",id()));
        assertFalse(exam.toString().contains("expectedAnswer"));
        assertFalse(exam.toString().contains("解析"));
        var iid=required(exam,"practiceId");
        assertEquals(403,assertThrows(BusinessException.class,()->practices.operate(user,iid,"hints",obj().put("requestId",id()))).getCode());
        assertEquals(3,exam.at("/questions/0/coverage").size());
        assertEquals(403,assertThrows(BusinessException.class,()->practices.create(user,
                base.deepCopy().put("unitId","u1").put("requestId",id()))).getCode());
        var copied=obj().put("requestId",id()).put("content","帮我解一下 "+exam.at("/questions/0/prompt").asText());
        assertEquals(403,assertThrows(BusinessException.class,()->workflow.chat(user,copied)).getCode());
        var byId=obj().put("requestId",id()).put("content","给提示").put("questionId",exam.at("/questions/1/questionId").asText());
        assertEquals(403,assertThrows(BusinessException.class,()->workflow.chat(user,byId)).getCode());
        var save=obj().put("requestId",id());
        save.putArray("answers").add(-2).add(-1);
        practices.operate(user,iid,"answers",save);
        assertEquals(-1,practices.read(user,iid).state().at("/answers/1").asInt());
        var submit=obj().put("requestId",id());
        var score=practices.operate(user,iid,"submit",submit);
        assertEquals(50,score.get("score").asInt());
        var report=new ProjectRecords(store).report(user,store.read(user,pid,false),"day","d",null);
        assertEquals(4,report.path("evidence").size());
        for(var row:report.path("evidence")) {
            assertTrue(row.hasNonNull("questionId"));
            assertTrue(row.hasNonNull("submittedAt"));
            assertTrue(row.hasNonNull("score"));
            assertEquals("d",row.path("dayId").asText());
        }
        assertEquals(score,practices.operate(user,iid,"submit",submit));
        assertEquals(1,store.db.queryForObject("select count(*) from mistake_record where user_id=?",Integer.class,user));
    }
    @Test void pendingPaperIsAtomicAndFrozenUntilValidatedRetry() { pending(false); }
    @Test void unreliablePaperHasBoundedAttempts() { pending(true); }
    private void pending(boolean exhaust) {
        String user=id(),iid=id();
        var created=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","ACTIVE");
            var day=p.putObject("plan").putArray("days").addObject().put("dayId","d");
            day.putObject("assessment").put("status","IN_PROGRESS");
            var units=day.putArray("units");
            for(int i=0;i<2;i++) units.addObject().put("title","单元"+i).put("unitId","u"+i);
            return obj();
        });
        String pid=required(created,"projectId");
        var paper=obj().put("practiceId",iid).put("scope","daily").put("dayId","d");
        var questions=paper.putArray("questions");
        var keys=obj().arrayNode();
        for(int i=0;i<2;i++) {
            questions.addObject().put("questionId",id()).put("nodeId","n"+i).put("unitId","u"+i)
                    .put("questionType",i==0?"numeric":"short").put("prompt","写出6+4");
            keys.add(i==0?obj().put("expectedAnswer",10).put("explanation","十"):RubricTest.key(5));
        }
        store.db.update("insert into practice_instance values(?,?,?,?,?,?,?,?,?)",iid,pid,user,null,id(),hash(paper),
                paper.toString(),keys.toString(),obj().put("state","IN_PROGRESS").put("revision",1).put("hints",0).toString());
        var req=obj().put("requestId",id());
        req.putArray("answers").add(11).add("6+4=10");
        when(client.json(eq(STAR),anyString(),anyString(),anyList())).thenReturn(
                obj().put("score",5).put("uncertain",false),RubricTest.mark(5,5),RubricTest.approved());
        var pending=practices.operate(user,iid,"submit",req);
        assertEquals(pending,practices.operate(user,iid,"submit",req.deepCopy()));
        assertEquals("REVIEW_PENDING",pending.path("gradingStatus").asText());
        var saved=practices.read(user,iid).state();
        assertEquals(req.get("answers"),saved.get("answers"));
        assertFalse(saved.has("result"));
        assertFalse(pending.has("results"));
        assertThrows(BusinessException.class,()->practices.operate(user,iid,"answers",req.deepCopy().put("requestId",id())));
        assertEquals(0,store.db.queryForObject("select count(*) from mastery_evidence where project_id=?",Integer.class,pid));
        assertEquals(0,store.db.queryForObject("select count(*) from mistake_record where user_id=?",Integer.class,user));
        capture(user,iid,"pending",2);
        assertTrue(saved.path("canRetry").asBoolean());
        assertEquals(1,saved.path("reviewAttempts").asInt());
        assertThrows(BusinessException.class,()->practices.operate(user,iid,"submit",obj().put("requestId",id()).put("practiceRevision",1)));
        assertThrows(BusinessException.class,()->practices.operate(user,iid,"submit",obj().put("requestId",id()).put("practiceRevision",2).put("attachmentHash","replacement")));
        assertThrows(BusinessException.class,()->practices.read(id(),iid));
        if(exhaust) {
            when(client.json(eq(STAR),anyString(),anyString(),anyList())).thenReturn(obj().put("uncertain",true));
            for(int rev=2;rev<=3;rev++) {
                var res=practices.operate(user,iid,"submit",obj().put("requestId",id()).put("practiceRevision",rev));
                assertEquals(rev<3,res.path("canRetry").asBoolean());
                assertEquals(rev,res.path("reviewAttempts").asInt());
            }
            assertThrows(BusinessException.class,()->practices.operate(user,iid,"submit",obj().put("requestId",id()).put("practiceRevision",4)));
            assertEquals(0,store.db.queryForObject("select count(*) from mastery_evidence where project_id=?",Integer.class,pid));
            capture(user,iid,"exhausted",4);
            assertEquals(3,store.db.queryForObject("select count(*) from attempt_event where instance_id=?",Integer.class,iid));
            return;
        }
        var retry=obj().put("requestId",id()).put("practiceRevision",2);
        var graded=practices.operate(user,iid,"submit",retry);
        assertEquals(graded,practices.operate(user,iid,"submit",retry.deepCopy()));
        capture(user,iid,"regraded",3);
        assertEquals(50,graded.path("score").asInt());
        assertEquals(100,graded.at("/results/1/score").asInt());
        assertEquals(2,store.db.queryForObject("select count(*) from mastery_evidence where project_id=?",Integer.class,pid));
        assertEquals(1,store.db.queryForObject("select count(*) from mistake_record where user_id=?",Integer.class,user));
        assertFalse(practices.read(user,iid).state().has("gradingStatus"));
    }
}
