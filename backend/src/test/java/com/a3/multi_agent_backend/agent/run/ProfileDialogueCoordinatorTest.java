package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.a3.multi_agent_backend.agent.planning.ProfileMaterials;
import com.a3.multi_agent_backend.agent.planning.ProfilePlanningDetails;
import com.a3.multi_agent_backend.common.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import static com.a3.multi_agent_backend.agent.run.AgentRun.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ProfileDialogueCoordinatorTest {
    @Test void explicitWeekendBudgetAndFutureStartAreConsistent() {
        var today = LocalDate.of(2026, 12, 13);
        var positive = NativeChatAgent.profileSchedule("从 2027-01-05 开始，2027-01-22 考试，工作日每天90分钟，周末每天120分钟",
                List.of(), today);
        org.assertj.core.api.SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(positive.startDate()).isEqualTo(LocalDate.of(2027, 1, 5));
            softly.assertThat(positive.deadline()).isEqualTo(LocalDate.of(2027, 1, 21));
            softly.assertThat(positive.weekendMinutes()).isEqualTo(120);
            softly.assertThat(positive.weekdaysOnly()).isFalse();
            var zero = NativeChatAgent.profileSchedule("每天45分钟，周末不学习", List.of(), today);
            softly.assertThat(zero.weekendMinutes()).isZero();
            softly.assertThat(zero.weekdaysOnly()).isTrue();
        });
    }

    @Test void paraphrasesAndMixedLanguageFillTheScheduleDeterministically() {
        var today = LocalDate.of(2027, 5, 1);
        var chinese = NativeChatAgent.profileSchedule("考试定在2027年6月12日，周一到周五每天抽一个半小时，双休日不安排",
                List.of(), today);
        var evening = NativeChatAgent.profileSchedule("平时晚上能腾出40分钟", List.of(), today);
        var bilingual = NativeChatAgent.profileSchedule("exam date 2027-02-28, weekdays 90 mins/day, weekend 0 min",
                List.of(), LocalDate.of(2026, 12, 13));
        var hours = NativeChatAgent.profileSchedule("1.5h", List.of("dailyMinutes"), today);
        org.assertj.core.api.SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(chinese.examDate()).isEqualTo(LocalDate.of(2027, 6, 12));
            softly.assertThat(chinese.dailyMinutes()).isEqualTo(90);
            softly.assertThat(chinese.weekendMinutes()).isZero();
            softly.assertThat(evening.dailyMinutes()).isEqualTo(40);
            softly.assertThat(bilingual.examDate()).isEqualTo(LocalDate.of(2027, 2, 28));
            softly.assertThat(bilingual.deadline()).isEqualTo(LocalDate.of(2027, 2, 27));
            softly.assertThat(bilingual.dailyMinutes()).isEqualTo(90);
            softly.assertThat(bilingual.weekendMinutes()).isZero();
            softly.assertThat(hours.dailyMinutes()).isEqualTo(90);
        });
    }

    @Test void naturalLanguageSkipCompletesOptionalDetailWithoutCallingTheModel() throws Exception {
        var input = core().withDiscovery(new Discovery(List.of(new DiscoveryQuestion("examScope", "要考哪几章？")),
                Map.of(), false));
        var star = new StarConversationAgent(models, null);
        when(models.json(any(), anyString(), anyString(), anyList()))
                .thenReturn(json.readTree("{\"accepted\":false,\"clarification\":\"请再确认范围。\"}"));
        var answer = star.interpretDetail("先不管这个，随便吧，你帮我定就行", input);
        assertThat(answer.planning()).isNotNull();
        assertThat(answer.planning().discovery().answers()).containsEntry("examScope", "暂未提供");
        verifyNoInteractions(models);
    }

    @Test void afterOneOptionalQuestionTheCoordinatorFinishesEvenIfTheModelRequestsAnother() throws Exception {
        decisions("{\"action\":\"ask\",\"field\":\"examScope\",\"question\":\"要考哪几章？\"}",
                "{\"action\":\"ask\",\"field\":\"weakPoints\",\"question\":\"哪个主题最薄弱？\"}");
        var input = core().withDiscovery(new Discovery(List.of(), Map.of("materials", "暂未关联资料"), false));
        var asked = agent.advance("owner", input, "先补基础", null);
        assertThat(asked.discovery().next().field()).isEqualTo("examScope");
        var answered = asked.withDiscovery(asked.discovery().answer("暂未提供"));
        var ready = agent.advance("owner", answered, "先不管这项", "profileDetail");
        assertThat(ready.discovery().reviewed()).isTrue();
        assertThat(ready.discovery().next()).isNull();
    }

    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final AgentModelClients models=mock(AgentModelClients.class);
    final ProfileMaterials materials=mock(ProfileMaterials.class);
    final ProfilePlanningDetails history=mock(ProfilePlanningDetails.class);
    final ProfileDialogueCoordinator agent=new ProfileDialogueCoordinator(models,materials,json,history);
    Planning core() {return new Planning("通过期末考试","零基础",LocalDate.now().plusDays(14),45,null,null,null,null).withCourseName("会计学");}
    void decisions(String... results) throws Exception {
        var nodes=new java.util.ArrayList<com.fasterxml.jackson.databind.JsonNode>();
        for(String result:results)nodes.add(json.readTree(result));
        var queue=new java.util.ArrayDeque<>(nodes);
        when(models.decision(anyString(),anyString(),any())).thenAnswer(invocation->queue.size()>1?queue.removeFirst():queue.getFirst());
        when(materials.validate(anyString(),anyList())).thenAnswer(invocation->invocation.getArgument(1));
    }
    @Test void accountingExampleGuidesTheModelThroughProfileAndAuthorizedMaterials() throws Exception {
        decisions(
                """
                {"action":"ask","field":"courseId","question":"这份学习画像是为哪门课建立的？"}
                """,
                """
                {"action":"ask","field":"goal","question":"你学会计学的主要目标是什么？"}
                """,
                """
                {"action":"ask","field":"foundation","question":"你目前学到哪里了？"}
                """,
                """
                {"action":"ask","field":"deadline","question":"请确认考试时间和能投入的学习时间。"}
                """,
                """
                {"action":"ask","field":"materials","question":"有老师的课件或复习提纲可以作为依据吗？"}
                """,
                """
                {"action":"read_materials","query":"会计学课程范围"}
                """,
                """
                {"action":"finish","summary":"零基础备战会计学期末，按已选课件和工作日时长安排，考试范围待核对。"}
                """);
        var input = new Planning(null, null, null, null, null, null, null, null);
        var askedCourse = agent.advance("owner", input, "你好，构建一份新的画像", null);
        assertThat(askedCourse.discovery().dialogue().field()).isEqualTo("courseId");
        var askedGoal = agent.advance("owner", askedCourse.withCourseName("会计学"), "会计学", "courseId");
        assertThat(askedGoal.discovery().dialogue().field()).isEqualTo("goal");

        var goal = "为了备战期末考试，并顺利通过";
        var withGoal = askedGoal.merge(new Planning(goal, null, null, null, null, null, null, null));
        var askedFoundation = agent.advance("owner", withGoal, goal, "goal");
        assertThat(askedFoundation.discovery().dialogue().field()).isEqualTo("foundation");
        var foundation = "我目前什么都没学，刚开始接触这门课";
        var withFoundation = askedFoundation.merge(new Planning(null, foundation, null, null, null, null, null, null));
        var askedDeadline = agent.advance("owner", withFoundation, foundation, "foundation");
        assertThat(askedDeadline.discovery().dialogue().field()).isEqualTo("deadline");

        var deadline = LocalDate.of(2026, 12, 30);
        var withTime = askedDeadline.merge(new Planning(null, null, deadline, 120, null, null, null, null));
        var askedMaterials = agent.advance("owner", withTime, "期末12.30日考，接下来的每个工作日可以学习2小时", "deadline");
        assertThat(askedMaterials.discovery().dialogue().field()).isEqualTo("materials");
        assertThat(askedMaterials.discovery().reviewed()).isFalse();
        verify(materials, never()).read(anyString(), anyList(), anyString());

        var link = new MaterialLink("accounting-overview", 1, "总论", "a".repeat(64));
        when(materials.select("owner", List.of(link.materialId()))).thenReturn(List.of(link));
        when(materials.read("owner", List.of(link), "会计学课程范围"))
                .thenReturn(List.of(Map.of("materialId", link.materialId(), "excerpt", "会计要素与会计等式")));
        var selected = agent.selectMaterials("owner", askedMaterials, List.of(link.materialId()));
        var draft = agent.advance("owner", selected, "已选择课件，先按课件范围安排", "materials");
        assertThat(draft.courseName()).isEqualTo("会计学");
        assertThat(draft.goal()).isEqualTo(goal);
        assertThat(draft.foundation()).isEqualTo(foundation);
        assertThat(draft.deadline()).isEqualTo(deadline);
        assertThat(draft.dailyMinutes()).isEqualTo(120);
        assertThat(draft.discovery().reviewed()).isTrue();
        assertThat(draft.discovery().dialogue().materials()).containsExactly(link);
        verify(materials).read("owner", List.of(link), "会计学课程范围");

        var prompt = ArgumentCaptor.forClass(String.class);
        var contexts = ArgumentCaptor.forClass(String.class);
        verify(models, times(7)).decision(prompt.capture(), contexts.capture(), any());
        assertThat(prompt.getAllValues()).allSatisfy(system -> assertThat(system)
                .contains("会计学备考模拟的决策样本", "你好，构建一份新的画像", "有老师的课件")
                .contains("样本中的用户信息不能带入当前画像"));
        assertThat(contexts.getAllValues().get(0)).doesNotContain("会计学");
        assertThat(contexts.getAllValues().get(6)).contains("会计要素与会计等式");
    }

    @Test void extractsAccountingBudgetAndKeepsUnspecifiedWeekendDistinctFromZero() throws Exception {
        var today = LocalDate.of(2026, 12, 13);
        var input = "期末12.30日考，接下来的每个工作日可以学习2小时";
        var fromText = NativeChatAgent.profileSchedule(input, List.of(), today);
        assertThat(fromText.examDate()).isEqualTo(LocalDate.of(2026, 12, 30));
        assertThat(fromText.deadline()).isEqualTo(LocalDate.of(2026, 12, 29));
        assertThat(fromText.dailyMinutes()).isEqualTo(120);
        assertThat(fromText.weekendMinutes()).isNull();
        assertThat(fromText.weekdaysOnly()).isTrue();
        var calendar = new com.a3.multi_agent_backend.agent.planning.StudyCalendar(fromText.dailyMinutes(),
                com.a3.multi_agent_backend.agent.planning.StudyCalendar.weekendLimit(fromText.dailyMinutes(), fromText.weekendMinutes(), fromText.weekdaysOnly()));
        assertThat(calendar.learningDates(today, fromText.deadline())).hasSize(12)
                .first().isEqualTo(LocalDate.of(2026, 12, 14));
        assertThat(calendar.totalMinutes(today, fromText.deadline())).isEqualTo(1440);
        var explicit = fromText.merge(NativeChatAgent.profileSchedule("周末不学习", List.of(), today));
        var restored = json.readValue(json.writeValueAsString(explicit), Planning.class);
        assertThat(restored.weekendMinutes()).isZero();
        assertThat(restored.examDate()).isEqualTo(fromText.examDate());
        assertThat(restored.dailyMinutes()).isEqualTo(120);
    }

    @Test void extractsExplicitRangeWithoutBorrowingFactsFromTheAccountingSample() {
        var today = LocalDate.of(2026, 12, 13);
        var input = NativeChatAgent.profileSchedule("我想做法语发音画像，学习周期从 2027-01-05 到 2027-01-18，每天45分钟",
                List.of(), today);
        assertThat(input.startDate()).isEqualTo(LocalDate.of(2027, 1, 5));
        assertThat(input.deadline()).isEqualTo(LocalDate.of(2027, 1, 18));
        assertThat(input.dailyMinutes()).isEqualTo(45);
        assertThat(input.examDate()).isNull();
        var vague = NativeChatAgent.profileSchedule("最近找时间，每天一会儿", List.of("deadline"), today);
        assertThat(ProfileDialogueCoordinator.missing(vague)).contains("deadline", "dailyMinutes");
        var partial = NativeChatAgent.profileSchedule("12月14日至29日，时长还没想好", List.of(), today);
        assertThat(partial.deadline()).isEqualTo(LocalDate.of(2026, 12, 29));
        assertThat(partial.dailyMinutes()).isNull();
        var ambiguous = NativeChatAgent.profileSchedule("可能是 2027-01-18 或 2027-01-19，每天45分钟", List.of("deadline"), today);
        assertThat(ambiguous.deadline()).isNull();
        assertThat(ambiguous.dailyMinutes()).isEqualTo(45);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource(value = {
            "我想做个学习画像：学法语，目标是三个月内能日常对话，完全零基础，学习周期2027-01-05到2027-01-18，每天45分钟，周末也学|法语|三个月内能日常对话|45|45",
            "请建立学习画像：课程是Python数据分析；学习目标：能独立画销售图表；从来没学过；从2027-01-05至2027-01-18；工作日40分钟，周末60分钟|Python数据分析|能独立画销售图表|40|60",
            "给我做一份学习画像：我准备学摄影。目标为能独立拍人像。目前从零开始。从1月5日至1月18日，每天30分钟，周末休息。|摄影|能独立拍人像|30|0"
    }, delimiter = '|')
    void oneTurnKeepsAllExplicitFactsAndAsksOnlyAboutCourseware(
            String text, String course, String goal, int weekday, int weekend) throws Exception {
        decisions("{\"action\":\"ask\",\"field\":\"courseId\",\"question\":\"请再确认课程。\"}",
                "{\"action\":\"finish\",\"summary\":\"可以开始了。\"}");
        var schedule = NativeChatAgent.profileSchedule(text, List.of(), LocalDate.of(2026, 12, 13));
        var planning = schedule.merge(NativeChatAgent.profileStatements(text, null));
        var result = agent.advance("owner", planning, text, null);
        assertThat(result.courseName()).isEqualTo(course);
        assertThat(result.goal()).isEqualTo(goal);
        assertThat(result.foundation()).isEqualTo("零基础");
        assertThat(result.startDate()).isEqualTo(LocalDate.of(2027, 1, 5));
        assertThat(result.deadline()).isEqualTo(LocalDate.of(2027, 1, 18));
        assertThat(result.dailyMinutes()).isEqualTo(weekday);
        assertThat(result.weekendMinutes()).isEqualTo(weekend);
        assertThat(result.discovery().dialogue().field()).isEqualTo("materials");
    }

    @Test void explainsPastExamBeforeAskingForNewSchedule() throws Exception {
        var text = "期末考试是2020-06-15，工作日每天45分钟";
        var today = LocalDate.of(2026, 12, 13);
        decisions("{\"action\":\"ask\",\"field\":\"deadline\",\"question\":\"请选择学习周期。\"}");
        var input = NativeChatAgent.profileSchedule(text, List.of("deadline"), today)
                .merge(new Planning("通过期末", "零基础", null, null, null, null, null, null).withCourseName("地理"));
        var next = agent.advance("owner", input, text, "deadline");
        assertThat(next.discovery().dialogue().field()).isEqualTo("deadline");
        assertThat(next.discovery().dialogue().question()).contains("2020-06-15", "这个日期已经过去", "学习周期");
        assertThat(next.dailyMinutes()).isEqualTo(45);
        assertThat(next.examDate()).isNull();
    }

    @Test void profileSummaryLimitsThreeMonthGoalToActualTwoWeekSchedule() throws Exception {
        decisions("{\"action\":\"finish\",\"summary\":\"两周就能达成三个月目标。\"}");
        var input = NativeChatAgent.profileSchedule("学习周期2027-01-05到2027-01-18，每天45分钟",
                List.of(), LocalDate.of(2026, 12, 13))
                .merge(new Planning("三个月内能日常对话", "零基础", null, null, null, null, null, null).withCourseName("法语"))
                .withDiscovery(new Discovery(List.of(), Map.of("materials", "暂未关联资料"), false, null));
        var summary = agent.advance("owner", input, "跳过课件", "materials").discovery().dialogue().summary();
        assertThat(summary).contains("三个月", "2027-01-05", "2027-01-18", "只覆盖", "阶段")
                .doesNotContain("两周就能达成");
    }

    @Test void explicitFieldsCanBeCollectedWhenTheModelTimesOut() {
        assertThat(NativeChatAgent.profileStatements("会计学", "courseId").courseName()).isEqualTo("会计学");
        var goal = NativeChatAgent.profileStatements("为了备战期末考试，并顺利通过", "goal");
        assertThat(goal.goal()).contains("备战期末考试", "通过");
        assertThat(goal.foundation()).isNull();
        assertThat(NativeChatAgent.profileStatements("我目前什么都没学，刚开始接触这门课", "foundation").foundation())
                .isEqualTo("零基础");
        when(models.decision(anyString(), anyString(), any())).thenThrow(new BusinessException(502, "timeout"));
        when(materials.validate(anyString(), anyList())).thenAnswer(call -> call.getArgument(1));
        var state = core().withSchedule(LocalDate.now().plusDays(15), true);
        assertThat(agent.advance("owner", state, "工作日每天两小时", "deadline").discovery().dialogue().field())
                .isEqualTo("materials");
    }

    @Test void oneTurnProfileWithExamStillOffersMaterialsBeforeConfirmation() throws Exception {
        decisions("{\"action\":\"finish\",\"summary\":\"备考需要14周\"}");
        var schedule = NativeChatAgent.profileSchedule("期末12.30日考，工作日每天2小时", List.of(), LocalDate.of(2026,12,13));
        var all = schedule.merge(new Planning("通过期末", "零基础", null, null, null, null, null, null).withCourseName("会计学"));
        var result = agent.advance("owner", all, "一次说齐", null);
        assertThat(result.discovery().dialogue().field()).isEqualTo("materials");
        assertThat(result.discovery().reviewed()).isFalse();
        var skipped = result.withDiscovery(result.discovery().answer("暂未提供"));
        var completed = agent.advance("owner", skipped, "没有课件", "profileDetail").discovery();
        assertThat(completed.reviewed()).isTrue();
        assertThat(completed.dialogue().summary()).contains("通过期末", "零基础", "考试范围待确认").doesNotContain("14周");
    }

    @Test void choosesSupplementBeforeCoreAndRestoresItsActualQuestion() throws Exception {
        decisions("{\"action\":\"ask\",\"field\":\"examScope\",\"question\":\"期末考哪些内容？\",\"purpose\":\"决定复习范围\"}");
        var sparse=new Planning("通过期末考试",null,null,null,null,null,null,null).withCourseName("会计学");
        var selected=agent.advance("owner",sparse,"会计学期末",null);
        var restored=json.readValue(json.writeValueAsString(selected),Planning.class);
        assertThat(new AgentRunStore.State("画像",null,null,null,Mode.PROFILE,null,restored).missing()).containsExactly("profileDetail");
        assertThat(restored.discovery().dialogue().question()).isEqualTo("期末考哪些内容？");
        verify(materials).validate("owner",List.of());
        verify(materials,never()).read(anyString(),anyList(),anyString());
    }
    @Test void refusesRepeatedDetailsThenAcceptsFinishWithoutInventingFields() throws Exception {
        decisions("{\"action\":\"ask\",\"field\":\"weakPoints\",\"question\":\"学过吗？\"}","{\"action\":\"finish\",\"summary\":\"基础较弱，每天45分钟先练会计分录。\"}");
        var input=core().merge(new Planning(null,null,null,null,null,null,List.of("会计分录"),null))
                .withDiscovery(new Discovery(List.of(), Map.of("materials", "暂未关联资料"), false));
        var ready=agent.advance("owner",input,"分录最难","foundation");
        assertThat(ready.discovery().reviewed()).isTrue();
        assertThat(ready.discovery().questions()).isEmpty();
        assertThat(ready.learningHistory()).isNull();
        verify(models,times(2)).decision(anyString(),anyString(),any());
    }
    @Test void toolsReadOnlyExplicitSelectionAndRequireReadingBeforeFinish() throws Exception {
        var link=new MaterialLink("mat-a",1,"老师课件","a".repeat(64));
        decisions("{\"action\":\"finish\",\"summary\":\"已经读过资料\"}","{\"action\":\"read_materials\",\"query\":\"分录\"}","{\"action\":\"finish\",\"summary\":\"从提供的分录片段出发，练习借贷分析。\"}");
        when(materials.read("owner",List.of(link),"分录")).thenReturn(List.of(Map.of("materialId","mat-a","excerpt","借贷记账法")));
        var input=core().withDiscovery(new Discovery(List.of(),Map.of(),false,new ProfileDialogue(null,null,null,null,List.of(),List.of(link))));
        var ready=agent.advance("owner",input,"选好了",null);
        assertThat(ready.discovery().dialogue().materials()).containsExactly(link);
        verify(materials).read("owner",List.of(link),"分录");
        var contexts=ArgumentCaptor.forClass(String.class);
        verify(models,times(3)).decision(anyString(),contexts.capture(),any());
        assertThat(contexts.getAllValues().get(2)).contains("借贷记账法");
    }
    @Test void numberedCoursePackIsReadLocallyWithoutPassingItsExcerptsToTheModel() {
        var selected = List.of(new MaterialLink("mat-a", 1, "ch1_基础.pdf", "a".repeat(64)));
        when(materials.validate("owner", selected)).thenReturn(selected);
        var input = core().withDiscovery(new Discovery(List.of(), Map.of(), false,
                new ProfileDialogue(null, null, null, null, List.of(), selected)));
        var result = agent.advance("owner", input, "已选好课件", "materials");
        assertThat(result.discovery().reviewed()).isTrue();
        assertThat(result.discovery().dialogue().materials()).isEqualTo(selected);
        verify(materials).read("owner", selected, "会计学");
        verifyNoInteractions(models);
    }

    @Test void invalidDecisionsHaveBoundedBudgetAndNeverBecomeDraft() throws Exception {
        decisions("{\"action\":\"finish\",\"summary\":\"没有必要收集基础\"}");
        assertThatThrownBy(()->agent.advance("owner",new Planning(null,null,null,null,null,null,null,null),"hello",null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("重试");
        verify(models,times(4)).decision(anyString(),anyString(),any());
    }
    @Test void permitsOneSpecificDifficultyClarificationWithoutReopeningAnsweredQuestion() throws Exception {
        decisions("{\"action\":\"ask\",\"field\":\"weakPoints\",\"refinesKnownDifficulty\":true,\"question\":\"写分录时主要卡在选账户还是借贷方向？\"}",
                "{\"action\":\"ask\",\"field\":\"weakPoints\",\"refinesKnownDifficulty\":true,\"question\":\"还是不清楚借贷方向吗？\"}",
                "{\"action\":\"finish\",\"summary\":\"先练习账户性质与增减方向的判断。\"}");
        var input=core().merge(new Planning(null,null,null,null,null,null,List.of("会计分录"),null))
                .withDiscovery(new Discovery(List.of(), Map.of("materials", "暂未关联资料"), false));
        var question=agent.advance("owner",input,"分录经常错",null);
        assertThat(question.discovery().next().field()).isEqualTo("weakPoints");
        var answer=question.withDiscovery(question.discovery().answer("主要是借贷方向"));
        assertThat(agent.advance("owner",answer,"主要是借贷方向","profileDetail").discovery().reviewed()).isTrue();
        verify(models,times(3)).decision(anyString(),anyString(),any());
    }
    @Test void courseChangeClearsPriorCourseFactsButKeepsTypedTimeBudget() {
        var old=core().withDiscovery(new Discovery(List.of(),Map.of("examScope","第一到三章"),true));
        var changed=old.merge(new Planning(null,null,null,null,null,null,null,null).withCourseName("英语六级"));
        assertThat(changed.foundation()).isNull();assertThat(changed.goal()).isNull();assertThat(changed.discovery()).isNull();
        assertThat(changed.dailyMinutes()).isEqualTo(45);assertThat(changed.deadline()).isEqualTo(old.deadline());
        var goal=old.merge(new Planning("从兴趣出发学习",null,null,null,null,null,null,null));
        assertThat(goal.discovery().answers()).doesNotContainKey("examScope");
    }

    @Test void prerequisiteCourseMentionIsNotParsedAsTargetCourse() {
        assertThat(NativeChatAgent.profileStatements("学过概率论，但是没有学过这门课", "foundation")).isNull();
        assertThat(NativeChatAgent.profileStatements("学过概率论，但是没有学过这门课", null)).isNull();
        assertThat(NativeChatAgent.profileStatements("学了微积分，但还没接触过计量经济学", "foundation")).isNull();
        assertThat(NativeChatAgent.profileStatements("想学好这门课应付期末", "goal").courseName()).isNull();
        assertThat(NativeChatAgent.profileStatements("我想学计量经济学", null).courseName()).isEqualTo("计量经济学");
        assertThat(NativeChatAgent.profileStatements("不是微观，是宏观经济学", "foundation").courseName()).isEqualTo("宏观经济学");
    }
}
