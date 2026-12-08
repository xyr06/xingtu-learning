package com.a3.multi_agent_backend.agent.course;

import com.a3.multi_agent_backend.agent.AgentExecutor.Event;
import com.a3.multi_agent_backend.agent.AgentExecutor.EventType;
import com.a3.multi_agent_backend.agent.AgentResult;
import com.a3.multi_agent_backend.agent.course.CourseQuestionAgent.CourseAccess;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "AGENT_M1_LIVE", matches = "1")
@ActiveProfiles("demo")
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./.env.m1-unused[.properties]",
        "model.deepseek.base-url=https://api.deepseek.com"
})
class CourseQuestionAgentLiveTest {
    @Autowired
    private CourseQuestionAgent agent;
    @Value("${agent.native.deepseek.model}")
    private String model;

    @Test
    void completesCourseLookupAgainstDeepSeekAndLocalDemoDatabase() {
        var events = new ArrayList<Event>();
        long start = System.nanoTime();
        var result = agent.answer(new CourseAccess("m1-demo", "计算机网络", "v1"),
                "TCP 如何利用序号、确认和重传处理数据丢失？请根据检索资料解释并附上对应的来源 ID。",
                () -> false, events::add);

        System.out.printf("M1_LIVE model=%s status=%s failure=%s modelCalls=%d toolCalls=%d elapsedMs=%d events=%s%n",
                model, result.status(), result.failure(), result.modelCalls(), result.toolCalls(),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), events.stream().map(Event::type).toList());
        assertThat(result.status()).isEqualTo(AgentResult.Status.SUCCEEDED);
        assertThat(result.modelCalls()).isGreaterThanOrEqualTo(2);
        assertThat(result.toolCalls()).isGreaterThanOrEqualTo(1);
        assertThat(result.answer()).contains("序号", "确认", "重传", "knowledge-point:DEMO_KP_4_1");
        assertThat(events).extracting(Event::type)
                .containsSubsequence(EventType.ACCEPTED, EventType.MODEL_CALL, EventType.TOOL_CALL,
                        EventType.MODEL_CALL, EventType.SUCCEEDED);
    }
}
