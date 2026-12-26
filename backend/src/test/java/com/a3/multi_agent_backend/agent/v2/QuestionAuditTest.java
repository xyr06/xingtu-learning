package com.a3.multi_agent_backend.agent.v2;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.a3.multi_agent_backend.agent.v2.ProjectStore.obj;

class QuestionAuditTest {
    @Test void separateResourcesFromMandatoryHelpers() {
        var verdict=obj();
        verdict.putArray("issues");
        var row=verdict.putArray("checks").addObject().put("feasible",false).put("proof","必须有人报题");
        assertNotNull(SelfStudy.failure(verdict,1));
        row.put("feasible",true).put("proof","按星图给的两组数据自己作图并对照");
        assertNull(SelfStudy.failure(verdict,1));
        assertNotNull(SelfStudy.failure(verdict,2));
        verdict.withArray("issues").add("同桌评分");
        assertNotNull(SelfStudy.failure(verdict,1));
    }

    @Test void remainderFollowsPythonFloorDivision() {
        assertFalse(ExampleSyntax.validRemainders("示范：-7%2=-1，错误"));
        assertFalse(ExampleSyntax.validRemainders("−5 % 2 为 −1"));
        assertTrue(ExampleSyntax.validRemainders("-7%2=1，7%-2=-1，0%2=0，n%2==0"));
        assertFalse(ExampleSyntax.validRemainders("3%0=0"));
    }

    @Test void demonstrationIsNotSubmissionEvidence() {
        var blocks=obj().arrayNode();
        blocks.addObject().putObject("body").put("text","```python");
        blocks.addObject().putObject("body").put("text","请独立实现");
        assertFalse(UnitAuthor.hasSolutionProgram(blocks,1));
        blocks.addObject().putObject("body").put("text","```python");
        assertTrue(UnitAuthor.hasSolutionProgram(blocks,1));
    }

    @Test void rejectSelfGradingOptions() {
        var q=obj().put("questionType","single").put("prompt","哪一句是错误的？");
        var option=q.putArray("options").addObject();
        for(String text:java.util.List.of("把借款判为权益。这一判断错误：借款是负债。","柜台属于资产。这一判断与理由都正确。")) {
            option.put("text",text);
            assertNotNull(PracticeSession.checkQuestion(q));
        }
        option.put("text","柜台是资产，因为店铺能控制和使用它。");
        assertNull(PracticeSession.checkQuestion(q));
    }

    @Test void rejectOrderedClassificationInStem() {
        var q=obj().put("questionType","single").put("prompt","甲乙丙分别属于资产、负债、权益，哪项判断和理由都对？");
        assertNotNull(PracticeSession.checkQuestion(q));
        q.put("prompt","甲乙丙分别属于哪类要素，哪项理由正确？");
        assertNull(PracticeSession.checkQuestion(q));
    }

    @Test void mixedSlotsDisclosuresAndPerSlotFeedback() {
        var item=obj().put("questionType","fill").put("prompt","___ 和（ ）");
        var grading=item.putObject("grading");
        grading.putArray("expectedAnswer").add(2).add(3);
        assertNotNull(PracticeSession.checkQuestion(item));
        item.put("prompt","___ 和 ___，所以答案是3");
        assertNotNull(PracticeSession.checkQuestion(item));
        item.put("prompt","___ 和 ___");
        assertNull(PracticeSession.checkQuestion(item));
        var result=new GradeEvidence(null).score(item,grading,obj().arrayNode().add(2).add(4));
        assertEquals("[true,false]",result.path("parts").toString());
        assertTrue(result.get("feedback").asText().contains("第1空正确"));
        assertFalse(result.get("correct").asBoolean());
    }

    @Test void preventCrossQuestionDisclosureInBothDirections() {
        var first=obj().put("prompt","差额为4000元，判断来源");
        var next=obj().put("prompt","求差额");
        next.putObject("grading").put("expectedAnswer",4000);
        var keys=obj().arrayNode().add(obj().put("expectedAnswer",4000));
        assertNotNull(PracticeSession.crossLeak(next,obj().arrayNode().add(first),keys));
        assertNotNull(PracticeSession.crossLeak(first,obj().arrayNode().add(next),keys));
        var fill=obj().put("questionType","fill").put("prompt","第一项是___。已知上一空是资产，请填___");
        fill.putObject("grading").putArray("expectedAnswer").add("资产").add("负债");
        assertNotNull(PracticeSession.checkQuestion(fill));
        first.put("prompt","甲有40000元");
        assertNull(PracticeSession.crossLeak(next,obj().arrayNode().add(first),keys));
    }

    @Test void shuffledKeyStillIdentifiesTheOnlyCorrectOption() {
        var raw=obj().put("right","应收款").put("wrong1","应付款").put("wrong2","借款").put("wrong3","预收款")
                .put("prompt","选资产").put("rubric","分类").put("explanation","说明")
                .put("hint1","一").put("hint2","二").put("hint3","三");
        for(int i=0;i<12;i++) {
            var q=ChoiceAuthor.assemble(raw);
            assertTrue(ChoiceAuthor.valid(q));
            var key=q.at("/grading/expectedAnswer").asText();
            assertEquals("应收款",q.path("options").get(key.charAt(0)-'A').path("text").asText());
        }
        assertFalse(ChoiceAuthor.valid(ChoiceAuthor.assemble(raw.put("wrong2","应收款"))));
    }

    @Test void rejectAnswerInFollowUpButKeepDistinctNumbers() {
        var q=obj().put("questionType","short").put("prompt","计算差额。既然差额为4000元，说明理由。");
        q.putObject("grading").put("expectedAnswer",4000);
        assertNotNull(PracticeSession.checkQuestion(q));
        q.put("prompt","14000元减10000元是多少？");
        assertNull(PracticeSession.checkQuestion(q));
    }

    @Test void countRepeatedAnswersAsSeparateSlots() {
        var q=obj().put("questionType","fill").put("prompt","___ + ___ = ___");
        var key=q.putObject("grading").putArray("expectedAnswer").add(3).add(3);
        assertNotNull(PracticeSession.checkQuestion(q));
        key.add(6);
        assertNull(PracticeSession.checkQuestion(q));
        q.put("prompt","填写两个空：\n___ + ___ = ___");
        assertNotNull(PracticeSession.checkQuestion(q));
    }
}
