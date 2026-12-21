package com.a3.multi_agent_backend.agent.run;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;

class DefaultQuestionRoutingTest {
    @ParameterizedTest
    @ValueSource(strings = {"为什么切开的苹果在空气中放一会儿会变褐色？", "苹果切开后为何变褐", "解释一下苹果变褐的原因",
            "请解释氧化反应", "海岬实验的编号是多少", "2027年期末考试在哪间教室", "别人资料里的编号是什么", "TCP怎么工作",
            "那双方交换什么呢", "What is the marine sensor calibration code"})
    void ordinaryQuestionsDoNotCollectACourse(String text) {
        assertThat((AgentRun.Mode) ReflectionTestUtils.invokeMethod(NativeChatAgent.class, "route", text))
                .isEqualTo(AgentRun.Mode.LEARNING_QA);
        var state = new AgentRunStore.State(text, null, null, null, AgentRun.Mode.LEARNING_QA, null, null);
        assertThat(state.missing()).isEmpty();
    }

    @Test
    void keepsCourseCollectionForPlanningAndBareCourseSelection() {
        var planning = new AgentRunStore.State("帮我创建学习画像", null, null, null, AgentRun.Mode.PROFILE, null, null);
        assertThat(planning.allMissing()).contains("courseId", "goal", "deadline");
        var label = new AgentRunStore.State("课程资料答疑", null, null, null, AgentRun.Mode.LEARNING_QA, null, null);
        assertThat(label.missing()).containsExactly("courseId");
        assertThat(ChatArithmetic.answer("1+1等于几")).isEqualTo("2");
        assertThat((AgentRun.Mode) ReflectionTestUtils.invokeMethod(NativeChatAgent.class, "route", "两周后"))
                .isEqualTo(AgentRun.Mode.AUTO);
    }
}
