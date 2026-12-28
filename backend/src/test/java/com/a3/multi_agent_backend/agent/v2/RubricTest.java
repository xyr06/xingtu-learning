package com.a3.multi_agent_backend.agent.v2;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RubricTest {
    @Test void repairIncompleteScaleWithoutChangingFrozenKeys() {
        var model=mock(AgentModelClients.class);
        var q=obj().put("questionType","short");
        var good=key(5).withObject("/pointsV1");
        var bad=good.deepCopy().put("total",6);
        when(model.json(any(),anyString(),anyString(),anyList())).thenReturn(bad,good);
        var answer=obj().put("expectedAnswer","原答案");
        Rubric.freeze(model,q,answer);
        assertEquals(good,answer.get("pointsV1"));
        verify(model).json(any(),anyString(),argThat((String body)->body.contains("\"verifiedSum\":5")&&body.contains("\"previousScale\"")),anyList());
        answer.set("pointsV1",bad);
        var ex=assertThrows(com.a3.multi_agent_backend.common.BusinessException.class,()->Rubric.freeze(model,q,answer));
        assertEquals("TOTAL_MISMATCH",Rubric.reason(ex));
        assertEquals("freeze",ex.getData().get("phase"));
        verify(model,times(2)).json(any(),anyString(),anyString(),anyList());
    }

    static ObjectNode key(int max) {
        var key=obj().put("expectedAnswer","6+4=10").put("explanation","合成十");
        key.putObject("pointsV1").put("total",max).putArray("items")
            .addObject().put("id","p1").put("criterion","算式").put("max",max);
        return key;
    }
    static ObjectNode mark(int n,int max) {
        var v=obj().put("uncertain",false).put("total",max);
        v.putArray("items").addObject().put("id","p1").put("earned",n).put("max",max)
            .put("met",n==max).put("basis","核对等式");
        return v;
    }
    @Test void fiveOfFiveCannotBecomeFiveOfHundred() {
        var client=mock(AgentModelClients.class);
        var v=mark(5,5);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(v,approved());
        var q=obj().put("questionType","short").put("prompt","6加4");
        var result=new GradeEvidence(client).score(q,key(5),com.fasterxml.jackson.databind.node.TextNode.valueOf("6+4=10"));
        assertEquals(100,result.path("score").asInt());
        assertTrue(result.path("correct").asBoolean());
    }
    @Test void scalarWithoutDenominatorIsUnreliable() {
        var client=mock(AgentModelClients.class);
        when(client.json(any(),anyString(),anyString(),anyList())).thenReturn(obj().put("uncertain",false).put("score",5).put("feedback","全部正确"));
        var q=obj().put("questionType","short");
        assertThrows(RuntimeException.class,()->new GradeEvidence(client).score(q,key(5),com.fasterxml.jackson.databind.node.TextNode.valueOf("6+4=10")));
    }
    static ObjectNode approved() {
        var audit=obj().put("consistent",true).put("uncertain",false);
        audit.putArray("issues");
        return audit;
    }

    @Test void pairedFactsAndConditions() {
        var data=obj();
        String prompt="甲组 (55, 48) (47, 55) 残差平方和与先加后平方";
        assertTrue(ResidualComparison.verify(data,prompt,"若残差全为同号或只剩一个非零残差，则两值可能相同。"));
        assertFalse(ResidualComparison.verify(obj(),prompt,"“逐项平方等于绝对偏差”是错误的，7的平方为49"));
        assertFalse(ResidualComparison.verify(obj(),prompt,"“两个残差同号，两值就相等”这一说法不成立"));
        assertTrue(ResidualComparison.verify(obj(),prompt,"逐项平方等于绝对偏差"));
        var scale=key(5).withObject("/pointsV1");
        ((ObjectNode)scale.at("/items/0")).put("criterion","解释两组算法不同的原因，包括正负相抵");
        ResidualComparison.clarify(prompt,scale);
        assertTrue(scale.at("/items/0/criterion").asText().contains("满分条件"));
        assertEquals(5,scale.at("/items/0/max").asInt());
        assertEquals(112,data.at("/verifiedPairs/0/difference").asInt());
        assertFalse(ResidualComparison.verify(obj(),prompt,"两项残差同号且非零，两值不可能相等"));
        assertFalse(ResidualComparison.verify(obj(),prompt,"仅当所有残差同号或至多一个非零时，平方和才可能等于先加后平方"));
        var model=mock(AgentModelClients.class);
        when(model.json(any(),anyString(),anyString(),anyList())).thenReturn(mark(5,5));
        var ex=assertThrows(com.a3.multi_agent_backend.common.BusinessException.class,()->Rubric.grade(model,obj().put("prompt",prompt),key(5),
                com.fasterxml.jackson.databind.node.TextNode.valueOf("只要两个残差同号，两值就相等")));
        assertEquals("COMPARISON",Rubric.reason(ex));
    }
    @Test void onlyRepairBasis() {
        var model=mock(AgentModelClients.class);
        var bad=mark(4,5);
        ((ObjectNode)bad.at("/items/0")).put("basis","零的平方为正");
        when(model.json(any(),anyString(),anyString(),anyList())).thenReturn(bad,obj().put("basis","零的平方为零").put("uncertain",false),approved());
        var scale=key(5);
        assertEquals(80,Rubric.grade(model,obj(),scale,obj()).path("score").asInt());
        assertEquals(key(5),scale);
        verify(model,times(3)).json(any(),anyString(),anyString(),anyList());
    }
    @Test void percentAndRounding() {
        for(var example:new int[][]{{5,5,100},{5,100,5},{4,5,80},{8,8,100},{999,1000,99},{2,3,66}}) {
            var result=Rubric.calculate(key(example[1]).get("pointsV1"),mark(example[0],example[1]));
            assertEquals(example[2],result.get("score").asInt());
            assertEquals(example[0]==example[1],result.get("correct").asBoolean());
        }
        assertEquals(0,new GradeEvidence(null).score(obj().put("questionType","short"),key(5),null).get("score").asInt());
    }
    @Test void invalidEvidence() {
        var scale=key(5).get("pointsV1");
        var duplicate=mark(5,5);
        duplicate.withArray("items").add(duplicate.at("/items/0").deepCopy());
        var inconsistent=mark(4,5);
        ((ObjectNode)inconsistent.at("/items/0")).put("met",true);
        var missing=mark(5,5);
        missing.withArray("items").removeAll();
        for(var bad:java.util.List.of(duplicate,missing,inconsistent,mark(-1,5),mark(6,5),mark(5,100),
                mark(5,5).put("uncertain",true),mark(5,5).put("score",5)))
            assertThrows(com.a3.multi_agent_backend.common.BusinessException.class,()->Rubric.calculate(scale,bad));
        assertThrows(com.a3.multi_agent_backend.common.BusinessException.class,()->Rubric.calculate(key(0).get("pointsV1"),mark(0,0)));
        var model=mock(AgentModelClients.class);
        var wrong=mark(5,5);
        ((ObjectNode)wrong.at("/items/0")).put("basis","完全错误");
        when(model.json(any(),anyString(),anyString(),anyList())).thenReturn(wrong,approved().put("consistent",false));
        assertThrows(com.a3.multi_agent_backend.common.BusinessException.class,()->Rubric.grade(model,obj(),key(5),obj()));
    }
    @Test void midnightUsesProjectZone() {
        var p=obj().put("timezone","Asia/Shanghai").put("version",3).put("status","ACTIVE");
        var days=p.putObject("plan").putArray("days");
        for(int day:new int[]{21,22}) days.addObject().put("date","2026-12-"+day).put("dayId","d"+day);
        var midnight=java.time.Instant.parse("2026-12-21T16:00:00Z");
        assertEquals("d21",ProjectController.view(p,java.time.Clock.fixed(midnight.minusSeconds(1),java.time.ZoneOffset.UTC)).path("dayId").asText());
        assertEquals("d22",ProjectController.view(p,java.time.Clock.fixed(midnight,java.time.ZoneOffset.UTC)).path("dayId").asText());
    }
    @Test void dayProgressResetsOnlyTheConsecutiveRetryBudget() {
        var p=obj();
        var job=new LessonQueue.Job("j","owner","p",1,p,4,0);
        assertEquals(4,LessonQueue.failures(job));
        p.put("progressAttempt",4);
        assertEquals(1,LessonQueue.failures(job));
        assertEquals(3,LessonQueue.failures(new LessonQueue.Job("j","owner","p",1,p,6,0)));
    }
    @Test void accumulateFractionalSegmentsAndOverlapsBeforeRounding() {
        var day=obj();
        var a=java.time.Instant.parse("2025-12-21T15:59:00Z");
        StudyEvents.interval(day,a,a.plusMillis(30500));
        StudyEvents.interval(day,a.plusSeconds(1),a.plusSeconds(24));
        StudyEvents.interval(day,a.plusSeconds(40),a.plusMillis(69500));
        assertEquals(1,day.path("minutesDone").asInt());
    }
}
