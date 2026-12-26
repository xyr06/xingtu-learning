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
import static org.junit.jupiter.api.Assertions.*;

class MasteryReplayTest {
    @Test void bothRegressionFixturesSatisfyNormalEquations() {
        for(boolean descending:List.of(false,true)) {
            var data=RegressionDemo.workedExample(descending);
            assertEquals(6,data.at("/fit/SSE").asDouble());
            assertEquals(0,data.at("/fit/sum").asDouble());
            assertEquals(descending?-1:1,data.at("/fit/b").asDouble());
            double product=0;
            for(int i=0;i<5;i++) product+=i*data.at("/fit/residuals").get(i).asDouble();
            assertEquals(0,product);
        }
    }

    @Test void serverGeneratedRegressionKeys() {
        for(boolean neg:List.of(false,true)) {
            double[] expected=neg?new double[]{6.5,0,-1,5}:new double[]{11.5,5,1,1};
            int i=0;
            for(String metric:List.of("SSE","SUM","SLOPE","INTERCEPT")) {
                var q=RegressionQuestion.build(metric,neg);
                assertEquals(expected[i++],q.at("/grading/expectedAnswer").asDouble());
                assertEquals(3,q.at("/grading/hints").size());
            }
        }
    }

    @Test void uShapeHasZeroLinearTrendButNonzeroErrors() {
        var data=RegressionDemo.zeroLinearTrend();
        assertEquals(0,data.path("correlation").asDouble());
        assertEquals(0,data.at("/fit/b").asDouble());
        assertEquals(2,data.at("/fit/a").asDouble());
        assertEquals(14,data.at("/fit/SSE").asDouble());
        assertEquals(0,data.path("Sxy").asDouble());
    }

    @Test void generatedDataAndCompoundQuestionStayConsistent() {
        var table=RegressionDemo.residualTable(RegressionDemo.workedExample(false));
        assertTrue(table.contains("2 | 1 | 3.0 | -2.0 | 4.0"));
        assertTrue(table.contains("残差平方和为 8.5"));
        for(int seed=0;seed<10;seed++) for(boolean negative:List.of(false,true)) {
            double b=RegressionQuestion.build("SLOPE",negative,seed).at("/grading/expectedAnswer").asDouble();
            double a=RegressionQuestion.build("INTERCEPT",negative,seed).at("/grading/expectedAnswer").asDouble();
            assertEquals(3.0,a+2*b,1e-10);
        }
        var q=RegressionQuestion.build("PREDICT",false,0);
        assertTrue(q.get("prompt").asText().contains("因果"));
        assertTrue(q.at("/grading/expectedAnswer").asText().contains("= 24"));
    }

    @Test void parameterBounds() {
        var demo=RegressionDemo.example();
        var x=demo.get("x");
        var y=demo.get("y");
        var params=obj().put("a",0).put("b",2);
        var result=RegressionDemo.evaluate(x,y,params);
        assertEquals(-1,result.at("/residuals/2").asInt());
        assertEquals(6,result.at("/predictions/2").asInt());
        var constant=obj().putArray("x").add(1).add(1).add(1);
        assertThrows(BusinessException.class,()->RegressionDemo.evaluate(constant,y,params));
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-2.1,4.1})
            assertThrows(BusinessException.class,()->RegressionDemo.parameters(params.deepCopy().put("a",value)));
        assertThrows(BusinessException.class,()->RegressionDemo.parameters(params.deepCopy().put("b",-1.1)));
        assertThrows(BusinessException.class,()->RegressionDemo.parameters(params.deepCopy().put("script","ignored")));
        var many=obj().putArray("points");
        for(int i=0;i<101;i++) many.add(i%2);
        assertThrows(BusinessException.class,()->RegressionDemo.evaluate(many,many,params));
    }

    @Test void everyMinuteHasOneUse() {
        for(int n=1;n<=1440;n++) {
            int total=0;
            for(var slot:UnitAuthor.timing(n)) {
                assertTrue(slot.asInt()>=0);
                total+=slot.asInt();
            }
            assertEquals(n,total);
        }
    }

    @Test void finalTestIncludesWeakHistoryAndRespectsMinutes() {
        var p=obj();
        p.putObject("mastery").put("n1","REVIEW");
        var days=p.putObject("plan").putArray("days");
        for(int i=0;i<4;i++) {
            var d=days.addObject().put("dayId","d"+i).put("phaseId","p"+i);
            d.putArray("units").addObject().put("status","COMPLETED").put("unitId","u"+i).putArray("nodeIds").add("n"+i);
        }
        var last=(ObjectNode)days.get(3);
        last.putObject("assessment").put("minutes",9);
        var targets=(ArrayNode)last.get("units").deepCopy();
        PracticeSession.addReviewTargets(p,last,"final",targets);
        assertEquals(3,targets.size());
        assertEquals("u1",targets.get(1).path("unitId").asText());
        assertTrue(targets.get(1).get("review").asBoolean());
        assertFalse(days.get(1).at("/units/0").has("review"));
        var daily=(ArrayNode)last.get("units").deepCopy();
        PracticeSession.addReviewTargets(p,last,"daily",daily);
        assertEquals(2,daily.size());
        var phase=(ArrayNode)last.get("units").deepCopy();
        PracticeSession.addReviewTargets(p,last,"phase",phase);
        assertEquals(1,phase.size());
    }

    @Test void unitsAndPrecision() {
        var grader=new GradeEvidence(null);
        var q=obj().put("questionType","numeric").put("unit","cm");
        var key=obj().put("expectedAnswer",100).put("relativeTolerance",0.01);
        assertTrue(grader.score(q,key,obj().put("value",101).put("unit","cm")).get("correct").asBoolean());
        assertFalse(grader.score(q,key,obj().put("value",101.1).put("unit","cm")).get("correct").asBoolean());
        var wrong=grader.score(q,key,obj().put("value",100).put("unit","m"));
        assertFalse(wrong.get("correct").asBoolean());
        assertEquals("UNIT",wrong.get("errorType").asText());
        assertThrows(BusinessException.class,()->grader.score(q,key,TextNode.valueOf("NaN")));
    }

    @Test void voidedQuestionsAreNotAttempts() {
        var e=obj().put("instance","a").put("date","2026-12-14").put("correct",true);
        var b=e.deepCopy().put("instance","b").put("date","2026-12-17");
        assertEquals("STABLE",GradeEvidence.project(List.of(e,b)));
        assertEquals("EXPOSED",GradeEvidence.project(List.of(e,b,e.deepCopy().put("disposition","VOID"))));
        assertEquals("UNSEEN",GradeEvidence.project(List.of(e,e.deepCopy().put("disposition","VOID"))));
    }

    @Test void statusAndTimer() {
        var e=obj().put("correct",true).put("hints",1).put("instance","a").put("date","2026-12-14");
        var a=e.deepCopy().put("hints",0).put("instance","b");
        var b=a.deepCopy().put("instance","c");
        assertEquals("GUIDED",GradeEvidence.project(List.of(e)));
        assertEquals("BASIC",GradeEvidence.project(List.of(e,a,b)));
        assertEquals("TRANSFER",GradeEvidence.project(List.of(e,a,b.put("transfer",true))));
        assertEquals("STABLE",GradeEvidence.project(List.of(e,a,b.put("date","2026-12-16"))));
        var d=obj();
        var t=Instant.EPOCH;
        StudyEvents.interval(d,t,t.plusSeconds(1200));
        StudyEvents.interval(d,t.plusSeconds(600),t.plusSeconds(1800));
        assertEquals(30,d.get("minutesDone").asInt());
        var vectors=UnitAuthor.regression().get("vectors");
        assertEquals(1,vectors.get(0).get("SSE").asDouble(),1e-12);
        assertEquals(1.0/6,vectors.get(1).get("SSE").asDouble(),1e-12);
    }
}
