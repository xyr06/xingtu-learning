package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.service.ContentSafetyService;
import org.junit.jupiter.api.Test;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ControlAuthorizationTest {
    @Test void onlyReplaceGroundedCourseWhenItWasActuallyBackground() {
        for(String initial:new String[]{"概率论","统计学"}) {
            var models=mock(AgentModelClients.class);
            var step=new ConversationStep(models,new ContentSafetyService());
            var input=obj().put("content","我学过概率论，刚开始统计学，想学假设检验。").put("status","PROFILING");
            var ask=obj().put("action","ask").put("title",initial).put("subjectQuote",initial).put("question","每天准备多久？");
            ask.putArray("facts").addObject().put("factId","prior").put("typedValue","概率论").put("kind","stated").put("label","先修");
            var review=obj().put("target",initial.equals("概率论")?"统计学":"假设检验");
            review.putArray("background").add("概率论");
            when(models.decision(anyString(),anyString(),any())).thenReturn(ask,review);
            assertEquals("统计学",step.decide(input).path("title").asText());
        }
    }

    @Test void diagnosticReplyDoesNotRequireNewCourseName() {
        var models=mock(AgentModelClients.class);
        var step=new ConversationStep(models,new ContentSafetyService());
        var input=obj().put("content","后者").put("status","PROFILING").put("previousQuestion","学计量看不懂还是不会独立做？");
        var ask=obj().put("action","ask").put("subjectQuote","计量").put("question","每天能学多久？");
        ask.putArray("facts").addObject().put("factId","level").put("typedValue","不会独立做").put("kind","stated").put("label","起点");
        when(models.decision(anyString(),anyString(),any())).thenReturn(ask);
        var result=step.decide(input);
        assertFalse(result.has("title"));
        assertEquals("不会独立做",result.at("/facts/0/typedValue").asText());
    }

    @Test void inferredTotalMustNotTruncateDailyRules() {
        var input=obj().put("title","会计").put("status","PROFILE_REVIEW").put("today","2026-12-14")
                .put("content","周六还能学三小时，其他不变");
        var draft=obj().put("action","draft");
        var cal=draft.putObject("calendar").put("start","2026-12-14").put("examDate","2026-12-30");
        var rules=cal.putArray("rules");
        rules.addObject().put("minutes",120).putArray("weekdays").add(1).add(2).add(3).add(4).add(5);
        rules.addObject().put("minutes",180).putArray("weekdays").add(6);
        var invented=draft.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)invented.get("calendar")).put("totalMinutes",1620);
        var models=mock(AgentModelClients.class);
        var step=new ConversationStep(models,new ContentSafetyService());
        when(models.decision(anyString(),anyString(),any())).thenReturn(invented,draft);
        assertEquals(1800,step.decide(input).at("/calendar/minutes").asInt());
        verify(models,times(2)).decision(anyString(),anyString(),any());

        var capped=invented.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)capped.get("calendar")).put("totalQuote","最多27小时");
        when(models.decision(anyString(),anyString(),any())).thenReturn(capped);
        input.put("content","周六还能学三小时，全部加起来最多27小时");
        assertEquals(1620,step.decide(input).at("/calendar/minutes").asInt());
    }

    @Test void rejectedControlCanOnlyReturnReadOnlyAdvice() {
        var models=mock(AgentModelClients.class);
        var step=new ConversationStep(models,new ContentSafetyService());
        var input=obj().put("content","时间不固定，不回答了，请建议周期").put("status","PROFILING");
        when(models.decision(anyString(),anyString(),any()))
                .thenReturn(obj().put("action","pause"))
                .thenReturn(obj().put("reason","仅拒答").put("command","KEEP"))
                .thenReturn(obj().put("action","answer").put("answer","建议先试四周，可调整").put("calendar","invalid"));
        var response=step.decide(input);
        assertEquals("answer",response.path("action").asText());
        assertFalse(response.has("calendar"));
    }

    @Test void inconsistentActionCannotChangeState() {
        for(String action:new String[]{"pause","resume","confirm"}) {
            var models=mock(AgentModelClients.class);
            var step=new ConversationStep(models,new ContentSafetyService());
            var input=obj().put("content","宏观经济学画像先放着待审 第三方支持我转达了 但我本人还没定 不能确认不能暂停")
                    .put("status","PROFILE_REVIEW");
            input.putObject("pending").put("visible",true).put("kind","profile");
            when(models.decision(anyString(),anyString(),any()))
                    .thenReturn(obj().put("action",action).put("reason","未决定"))
                    .thenReturn(obj().put("reason","本人未授权").put("command","KEEP"));
            var decision=step.decide(input);
            assertEquals("save",decision.path("action").asText());
            assertTrue(decision.path("controlUnverified").asBoolean());
            verify(models,times(2)).decision(anyString(),anyString(),any());
        }
    }
}
