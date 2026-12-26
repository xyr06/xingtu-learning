package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.util.concurrent.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"app.env-imports=optional:file:./.env.m4-unused[.properties]", "agent.runtime.worker-enabled=false"})
@ActiveProfiles("demo")
class ConfirmationRaceTest {
    @Autowired ProjectWorkflow workflow;
    @Autowired ProjectStore store;
    @MockitoBean ConversationStep step;
    @Test void previousApprovalCannotBecomeActionableAtMaterialsStage() {
        String user=id();
        var state=store.mutate(user,"chat",obj().put("requestId",id()),0,p->{
            p.put("status","MATERIALS");
            p.putObject("profile").put("draftId","alreadyAccepted").put("status","PENDING_CONFIRM");
            return obj();
        });
        when(step.decide(any())).thenAnswer(inv->{
            assertFalse(inv.<ObjectNode>getArgument(0).toString().contains("alreadyAccepted"));
            return obj().put("action","materials");
        });
        var input=obj().put("projectId",required(state,"projectId")).put("requestId",id()).put("content","无资料，继续规划");
        var response=workflow.chat(user,input);
        assertEquals("DESIGNING",response.get("status").asText());
        assertEquals(1,response.path("jobIds").size());
        assertEquals(response,workflow.chat(user,input));
    }

    @Test void mixedAnswerIsOnlyAPreviewUntilApplied() {
        String owner=id();
        var initial=store.mutate(owner,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","电路");
            p.putArray("facts").addObject().put("factId","hours").put("typedValue","一小时");
            var calendar=p.putObject("calendar").put("start","2026-12-18").put("durationDays",2);
            calendar.putArray("rules").addObject().put("sourceFactId","hours").put("minutes",60);
            p.set("calendar",CalendarCompiler.compile(calendar));
            workflow.profile(p);
            return obj();
        });
        String pid=required(initial,"projectId");
        var before=store.read(owner,pid,false);
        var d=obj().put("action","answer").put("answer","电阻衡量对电流的阻碍。");
        var candidate=d.putObject("proposedPatch").put("quote","改为每天半小时").put("factId","hours")
                .put("typedValue","每日30分钟").put("draftId","fake").put("expectedVersion",999);
        var request=obj().put("content","什么是电阻，另外改为每天半小时").put("projectId",pid).put("requestId",id());
        assertFalse(ProfileSuggestion.answer(before,d,request).has("proposedPatch"));
        var c=candidate.putObject("calendar").put("start","2026-12-18").put("durationDays",2);
        c.putArray("rules").addObject().put("sourceFactId","hours").put("minutes",30);
        assertFalse(ProfileSuggestion.answer(before,d,obj().put("content","只想问电阻")).has("proposedPatch"));
        when(step.decide(any())).thenReturn(d);
        var r=workflow.chat(owner,request);
        var proposal=(ObjectNode)r.get("proposedPatch");
        assertEquals(before.at("/pending/draftId"),proposal.get("draftId"));
        assertEquals(before.at("/pending/version").asLong(),proposal.path("expectedVersion").asLong());
        assertEquals(60,proposal.at("/patch/calendar/minutes").asInt());
        assertEquals(proposal,workflow.chat(owner,request).get("proposedPatch"));
        var after=store.read(owner,pid,false);
        assertEquals(before.get("pending"),after.get("pending"));
        assertFalse(after.at("/history/0").has("pendingHash"));
        String did=required(proposal,"draftId");
        workflow.patch(owner,pid,did,proposal.deepCopy().put("requestId",id()));
        var edited=store.read(owner,pid,false);
        assertEquals(60,edited.at("/pending/calendar/minutes").asInt());
        assertEquals("PROFILE_REVIEW",edited.path("status").asText());
        assertThrows(BusinessException.class,()->workflow.patch(owner,pid,did,proposal.deepCopy().put("requestId",id())));
    }
    @Test void savingPendingCannotApplyUnconfirmedModelEdits() {
        String owner=id();
        var initial=store.mutate(owner,"chat",obj().put("requestId",id()),0,p->{
            p.put("title","电路");
            p.putArray("facts").addObject().put("factId","hours").put("typedValue","一小时");
            p.putObject("calendar").put("minutes",60);
            workflow.profile(p);
            return obj();
        });
        String pid=required(initial,"projectId");
        var before=store.read(owner,pid,false);
        var save=obj().put("action","save").put("title","另一门课").put("refusedTopic","score");
        save.putObject("calendar").put("minutes",90);
        save.putArray("removeIds").add("hours");
        when(step.decide(any())).thenReturn(save);
        var response=workflow.chat(owner,obj().put("content","先存着别动").put("projectId",pid).put("requestId",id()));
        var after=store.read(owner,pid,false);
        assertEquals("save",response.get("action").asText());
        for(String key:List.of("pending","calendar","facts","title","status")) assertEquals(before.get(key),after.get(key));
        assertEquals("score",after.get("refusedTopic").asText());
    }

    @Test void longConversationHasBoundedLinkedExcerptsAndSixRecentTurns() {
        String owner=id(),sid=id(),other=id();
        for(int i=0;i<36;i++) {
            var turn=obj().put("id","turn"+i).put("user","前"+"学".repeat(150)+"尾"+i).put("assistant","旧回答");
            if(i==20) turn.putArray("attachmentIds").add("sensitive");
            store.db.update("insert into project_turn values(?,?,?,?,?,?)",owner,"",sid,id(),i,turn.toString());
        }
        var p=obj();
        var old=TurnMemory.history(store,owner,sid,p);
        assertEquals(23,old.size());
        assertEquals("turn6",old.get(0).get("messageId").asText());
        assertFalse(old.toString().contains("turn20"));
        assertFalse(old.toString().contains("旧回答"));
        assertTrue(old.get(0).get("userExcerpt").asText().endsWith("尾6"));
        assertEquals(6,p.path("history").size());
        assertEquals("turn30",p.at("/history/0/id").asText());
        assertTrue(TurnMemory.history(store,other,sid,obj()).isEmpty());
        assertTrue(TurnMemory.history(store,owner,other,obj()).isEmpty());
    }

    @Test void repeatedFactDoesNotResetIdleOrRewriteSource() {
        String owner=id(),rid=id();
        var ask=obj().put("action","ask").put("topicId","time").put("question","每天能安排多久？");
        ask.putArray("facts").addObject().put("factId","course").put("typedValue","审计").put("label","学科").put("kind","stated");
        when(step.decide(any())).thenReturn(ask);
        var first=workflow.chat(owner,obj().put("content","学审计").put("requestId",rid));
        String pid=required(first,"projectId");
        var saved=workflow.chat(owner,obj().put("projectId",pid).put("content","还不清楚").put("requestId",id()));
        assertEquals("save",saved.get("action").asText());
        var current=store.read(owner,pid,false);
        assertFalse(current.has("previousQuestion"));
        assertEquals(1,current.path("idle").asInt());
        assertEquals(rid,current.at("/facts/0/sourceRef").asText());
    }

    @Test void concurrentReplayAndSessionDeletion() throws Exception {
        var user=id();
        var request=obj().put("content","我准备学习计量").put("requestId",id());
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        when(step.decide(any())).thenAnswer(inv->{
            entered.countDown();
            assertTrue(release.await(10,TimeUnit.SECONDS));
            return obj().put("action","ask").put("question","每天可用多少时间？").put("topicId","time");
        });
        var first=CompletableFuture.supplyAsync(()->workflow.chat(user,request.deepCopy()));
        assertTrue(entered.await(10,TimeUnit.SECONDS));
        var second=CompletableFuture.supplyAsync(()->workflow.chat(user,request.deepCopy()));
        var conflict=assertThrows(BusinessException.class,()->workflow.chat(user,request.deepCopy().put("content","改动")));
        assertEquals(409,conflict.getCode());
        release.countDown();
        var original=first.get(10,TimeUnit.SECONDS);
        assertEquals(original,second.get(10,TimeUnit.SECONDS));
        verify(step,times(1)).decide(any());
        String sid=required(original,"sessionId"),pid=required(original,"projectId");
        store.db.update("update project_session set deleted=true where owner_id=? and session_id=?",user,sid);
        var turn=request.deepCopy().put("requestId",id()).put("projectId",pid);
        assertThrows(BusinessException.class,()->workflow.chat(user,turn.deepCopy().put("sessionId",sid)));
        var next=workflow.chat(user,turn);
        assertNotEquals(sid,required(next,"sessionId"));
        assertEquals(1,store.read(user,pid,false).path("history").size());
    }

    @Test void independentAnswersCanBecomeAProjectWithoutLosingTurns() {
        String user=id();
        var answer=obj().put("action","answer").put("answer","观察值减预测值。".repeat(20));
        var draft=obj().put("action","draft").put("title","计量");
        draft.putObject("calendar").put("days",2).put("minutes",60);
        draft.putArray("facts").addObject().put("factId","basis").put("typedValue","初学");
        when(step.decide(any())).thenReturn(answer,answer,draft);
        var first=obj().put("requestId",id()).put("content","以数据为例。".repeat(22)+"残差是什么");
        var r=workflow.chat(user,first);
        assertEquals(r,workflow.chat(user,first));
        assertFalse(r.has("projectId"));
        String sid=required(r,"sessionId");
        var next=obj().put("requestId",id()).put("content","举个例子").put("sessionId",sid).put("expectedVersion",1);
        assertThrows(BusinessException.class,()->workflow.chat(id(),next));
        var second=workflow.chat(user,next);
        assertEquals(2,second.get("revision").asInt());
        assertEquals(0,store.db.queryForObject("select count(*) from learning_project where owner_id=?",Integer.class,user));
        var promote=next.deepCopy().put("requestId",id()).put("content","给我做两天计划");
        assertThrows(BusinessException.class,()->workflow.chat(user,promote));
        var project=workflow.chat(user,promote.put("expectedVersion",2));
        assertEquals(sid,project.path("sessionId").asText());
        assertEquals("PROFILE_REVIEW",project.get("status").asText());
        assertEquals(3,store.read(user,required(project,"projectId"),false).path("history").size());
        assertEquals(List.of(1L,2L,3L),store.db.queryForList("select rev from project_turn where session_id=? order by rev",Long.class,sid));
        assertThrows(BusinessException.class,()->workflow.chat(user,next.deepCopy().put("requestId",id())));
    }

    @Test void retryAfterProviderFailure() {
        var user=id();
        var request=obj().put("requestId",id()).put("content","手算残差");
        when(step.decide(any())).thenThrow(new BusinessException(502,"模拟不可用"))
                .thenReturn(obj().put("action","answer").put("answer","观察值减预测值"));
        assertThrows(BusinessException.class,()->workflow.chat(user,request));
        assertEquals(0,store.db.queryForObject("select count(*) from project_command where owner_id=?",Integer.class,user));
        var recovered=workflow.chat(user,request);
        assertEquals(recovered,workflow.chat(user,request));
        verify(step,times(2)).decide(any());
    }

    @Test void editInvalidatesConfirmation() {
        String user=id();
        var d=obj().put("action","draft").put("title","计量");
        d.putObject("calendar").put("days",2).put("minutes",60);
        d.putArray("facts").addObject().put("factId","basis").put("typedValue","初学");
        when(step.decide(any())).thenReturn(d);
        var r=workflow.chat(user,obj().put("content","开始").put("requestId",id()));
        var old=(ObjectNode)r.get("pending");
        var request=obj().put("requestId",id()).put("expectedVersion",1).put("factId","basis");
        request.putObject("patch").put("typedValue","进阶");
        var changed=workflow.patch(user,required(r,"projectId"),required(old,"draftId"),request);
        assertEquals(2,changed.path("version").asInt());
        assertEquals("进阶",changed.at("/facts/0/typedValue").asText());
        assertEquals(409,assertThrows(BusinessException.class,()->workflow.confirm(user,old.put("requestId",id()))).getCode());
    }

    @Test void spokenApprovalMustReferToVisibleVersion() throws Exception {
        String user=id();
        var d=obj().put("action","draft").put("title","计量");
        d.putObject("calendar").put("days",2).put("minutes",60);
        d.putArray("facts").addObject().put("factId","basis").put("typedValue","初学");
        when(step.decide(any())).thenReturn(d);
        var r=workflow.chat(user,obj().put("content","开始").put("requestId",id()));
        String pid=required(r,"projectId"),did=required(r.get("pending"),"draftId");
        var edit=obj().put("requestId",id()).put("expectedVersion",1).put("factId","basis");
        edit.putObject("patch").put("typedValue","进阶");
        var latest=workflow.patch(user,pid,did,edit);
        var approval=obj().put("action","confirm").put("draftId",did);
        when(step.decide(any())).thenReturn(approval);
        var oral=obj().put("content","可以").put("requestId",id()).put("projectId",pid).put("sessionId",required(r,"sessionId"));
        var blocked=workflow.chat(user,oral);
        assertEquals("ask",blocked.path("action").asText());
        assertEquals("PROFILE_REVIEW",blocked.path("status").asText());
        var started=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        when(step.decide(any())).thenAnswer(inv->{
            started.countDown();
            assertTrue(release.await(10,TimeUnit.SECONDS));
            return approval;
        });
        var spoken=CompletableFuture.supplyAsync(()->assertThrows(BusinessException.class,
                ()->workflow.chat(user,oral.deepCopy().put("requestId",id()))).getCode());
        assertTrue(started.await(10,TimeUnit.SECONDS));
        try {
            var button=latest.deepCopy().put("requestId",id());
            assertTrue(workflow.confirm(user,button).path("confirmed").asBoolean());
        } finally {release.countDown();}
        assertEquals(409,spoken.get(10,TimeUnit.SECONDS));
        assertEquals("MATERIALS",store.read(user,pid,false).path("status").asText());
        assertEquals(1,store.db.queryForObject("select count(*) from project_fact where project_id=?",Integer.class,pid));
    }

    @Test void race() throws Exception {
        String user=id();
        var turn=obj().put("content","学习计量").put("requestId",id());
        var d=obj().put("action","draft").put("title","计量");
        d.putObject("calendar").put("days",2).put("minutes",60);
        d.putArray("facts").addObject().put("factId","subject").put("typedValue","计量");
        when(step.decide(any())).thenReturn(d);
        var r=workflow.chat(user,turn);
        assertEquals(r,workflow.chat(user,turn));
        verify(step,times(1)).decide(any());
        var pid=required(r,"projectId");
        assertThrows(BusinessException.class,()->store.read(id(),pid,false));
        ObjectNode button=((ObjectNode)r.path("pending")).deepCopy().put("requestId",id());
        var invalid=button.deepCopy().put("requestId",id()).put("contentHash","old");
        assertEquals(409,assertThrows(BusinessException.class,()->workflow.confirm(user,invalid)).getCode());
        var results=java.util.stream.IntStream.range(0,6).mapToObj(i->CompletableFuture.supplyAsync(()->{
            try {return workflow.confirm(user,button.deepCopy().put("requestId",id())).get("confirmed").asBoolean()?200:500;}
            catch(BusinessException e){return e.getCode();}
        })).toList();
        assertEquals(List.of(200,409,409,409,409,409),results.stream().map(CompletableFuture::join).sorted().toList());
        assertEquals("MATERIALS",store.read(user,pid,false).get("status").asText());
        assertEquals(1,store.db.queryForObject("select count(*) from project_fact where project_id=?",Integer.class,pid));
        assertEquals(0,store.db.queryForObject("select count(*) from generation_outbox where project_id=?",Integer.class,pid));
    }
}
