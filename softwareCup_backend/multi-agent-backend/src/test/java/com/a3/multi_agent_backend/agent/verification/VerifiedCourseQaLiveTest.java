package com.a3.multi_agent_backend.agent.verification;

import com.a3.multi_agent_backend.utils.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "AGENT_M2_LIVE", matches = "1")
@ActiveProfiles("demo")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./.env.m2-unused[.properties]",
        "model.deepseek.base-url=https://api.deepseek.com",
        "agent.native.qa.public-source-types=original_demo"
})
class VerifiedCourseQaLiveTest {
    @Autowired private MockMvc mvc;
    @Autowired private JwtUtil jwt;
    @Autowired private ObjectMapper json;

    @Test
    void authenticatesAndPersistsVerifiedPublicEvidenceThroughStarChat() throws Exception {
        String owner = jwt.genToken(Map.of("id", "m2-qa-owner"));
        String other = jwt.genToken(Map.of("id", "m2-qa-other"));
        var catalog = json.readTree(mvc.perform(get("/chat/courses").header("Token", owner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data");
        long courseId = 0;
        for (JsonNode course : catalog) {
            if ("计算机网络".equals(course.path("courseName").asText())
                    && "v1".equals(course.path("courseVersion").asText())) {
                courseId = course.path("id").asLong();
            }
        }
        assertThat(courseId).isPositive();
        long start = System.nanoTime();
        JsonNode response = send(owner, courseId, "TCP 如何通过序号、确认和超时重传实现可靠传输？");
        JsonNode data = response.path("data");
        System.out.printf("M2_LIVE passed=%s reason=%s model=%s calls=%s revisions=%s elapsedMs=%d%n",
                data.at("/trust/passed"), data.at("/trust/reason").asText(), data.at("/trust/model").asText(),
                data.at("/trust/modelCalls"), data.at("/trust/revisions"),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        assertThat(response.path("code").asInt()).isEqualTo(200);
        assertThat(data.at("/trust/passed").asBoolean()).isTrue();
        assertThat(data.at("/trust/method").asText()).isEqualTo("independent_claim_verification");
        assertThat(data.at("/trust/modelCalls").asInt()).isBetween(2, 4);
        assertThat(data.at("/assistantMessage/content").asText()).contains("序号", "确认", "重传", "[1]");
        assertThat(data.at("/artifact/type").asText()).isEqualTo("source_citations");
        assertThat(data.at("/artifact/payload/citations").toString()).contains("knowledge-point:DEMO_KP_4_1", "contentHash");

        String sessionId = data.path("sessionId").asText();
        JsonNode history = readHistory(owner, sessionId);
        assertThat(history.path("data").toString()).contains(data.at("/artifact/artifactId").asText(),
                data.at("/trust/verificationId").asText());
        assertThat(readHistory(other, sessionId).path("code").asInt()).isNotEqualTo(200);

        JsonNode noEvidence = send(owner, courseId, "M2unknownterm928317").path("data");
        assertThat(noEvidence.at("/trust/reason").asText()).isEqualTo("NO_EVIDENCE");
        assertThat(noEvidence.at("/trust/modelCalls").asInt()).isZero();
        assertThat(noEvidence.at("/assistantMessage/content").asText()).contains("没有找到足够");
        assertThat(noEvidence.path("artifact").isNull()).isTrue();
        assertThat(send(owner, Long.MAX_VALUE, "查询课程").path("code").asInt()).isNotEqualTo(200);
    }

    private JsonNode send(String token, long course, String content) throws Exception {
        return json.readTree(mvc.perform(post("/chat/send").header("Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of(
                                "mode", "learning_qa", "courseKnowledgeId", course, "content", content))))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode readHistory(String token, String sessionId) throws Exception {
        return json.readTree(mvc.perform(get("/chat/messages").header("Token", token).param("sessionId", sessionId))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
