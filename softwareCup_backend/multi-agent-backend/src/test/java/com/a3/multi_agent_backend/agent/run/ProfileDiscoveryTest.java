package com.a3.multi_agent_backend.agent.run;

import com.a3.multi_agent_backend.agent.AgentModelClients;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ProfileDiscoveryTest {
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final AgentModelClients models=mock(AgentModelClients.class);
    final StarConversationAgent agent=new StarConversationAgent(models,null);
    AgentRun.Planning core() {
        return new AgentRun.Planning("应付考试","基础一般",LocalDate.now().plusDays(14),45,
                null,null,null,null).withCourseName("会计学");
    }
    void result(String text) throws Exception {
        when(models.json(any(),anyString(),anyString(),anyList())).thenReturn(json.readTree(text));
    }
    @Test void modelChoosesQuestionsWithoutRepeatingKnownContext() throws Exception {
        result("""
            {"questions":[{"field":"examScope","question":"考什么范围？"},
            {"field":"weakPoints","question":"最难的是哪部分？"},
            {"field":"materials","question":"有指定教材吗？"},
            {"field":"learningHistory","question":"学过吗？"}]}
            """);
        var known=core().merge(new AgentRun.Planning(null,null,null,null,null,null,List.of("会计分录"),null))
                .withDiscovery(new AgentRun.Discovery(List.of(),Map.of("examScope","期末第一到四章"),false));
        var review=agent.reviewProfile(known);
        assertThat(review.questions()).extracting(AgentRun.DiscoveryQuestion::field).containsExactly("materials");
        assertThat(review.answers()).containsEntry("examScope","期末第一到四章");
        assertThat(review.reviewed()).isTrue();
    }
    @Test void sufficientInformationNeedsNoArtificialQuestions() throws Exception {
        result("{\"questions\":[]}");
        assertThat(agent.reviewProfile(core()).next()).isNull();
    }
    @Test void skipAdvancesDurablyWithoutCallingModel() throws Exception {
        var input=core().withDiscovery(new AgentRun.Discovery(List.of(
                new AgentRun.DiscoveryQuestion("examScope","考试范围是什么？"),
                new AgentRun.DiscoveryQuestion("materials","有指定教材吗？")),Map.of()));
        var skipped=agent.answerDetail("跳过这题",input);
        verifyNoInteractions(models);
        assertThat(skipped.discovery().answers()).containsEntry("examScope","暂未提供");
        var restored=json.readValue(json.writeValueAsString(skipped),AgentRun.Planning.class);
        assertThat(restored.discovery().next().field()).isEqualTo("materials");
        assertThat(new AgentRunStore.State("画像",null,null,null,AgentRun.Mode.PROFILE,null,restored).missing())
                .containsExactly("profileDetail");
    }
    @Test void oneAnswerCanResolveSeveralQuestionsAndKeepsWeakPoints() throws Exception {
        result("""
            {"accepted":true,"goal":"准备期末考试第一到四章","weakPoints":["会计分录"],
            "details":{"examScope":"第一到四章","materials":"老师的课件"}}
            """);
        var input=core().withDiscovery(new AgentRun.Discovery(List.of(
                new AgentRun.DiscoveryQuestion("examScope","考试范围？"),
                new AgentRun.DiscoveryQuestion("weakPoints","什么最难？")),Map.of()));
        var answer=agent.answerDetail("考第一到四章，分录最难，有老师课件",input);
        assertThat(answer.discovery().next()).isNull();
        assertThat(answer.weakPoints()).containsExactly("会计分录");
        assertThat(answer.goal()).contains("第一到四章");
        assertThat(answer.discovery().answers()).containsEntry("materials","老师的课件");
        assertThat(new AgentRunStore.State("画像",null,null,null,AgentRun.Mode.PROFILE,null,answer).missing()).isEmpty();
    }
    @Test void unclearAnswerDoesNotInventDetailsOrAdvance() throws Exception {
        result("{\"accepted\":false}");
        var input=core().withDiscovery(new AgentRun.Discovery(List.of(new AgentRun.DiscoveryQuestion("materials","有什么资料？")),Map.of()));
        assertThat(agent.answerDetail("随便说说",input)).isNull();
        assertThat(input.discovery().answers()).isEmpty();
    }
}
