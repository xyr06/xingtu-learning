package com.a3.multi_agent_backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 首轮复验（HTTP 层，非新增功能）：登录与鉴权、JSON 个人导入、练习与错题一致性、无 Key 流程。
 * 全部使用隔离 MySQL 与本地文件目录，供应商 Key 全部为空，真实模型调用为 0。
 */
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./src/test/resources/d1-materials-test.env[.properties]",
        "app.upload-dir=target/test-uploads/d1-recheck",
        "model.qwen-long.api-key=",
        "model.qwen-vl.api-key=",
        "model.deepseek.api-key="
})
@AutoConfigureMockMvc
class FirstRoundRecheckIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void publicDemoCoverWorksInLocalProfileAndPrivateRoutesStillRequireAuthentication() throws Exception {
        mvc.perform(get("/demo/media/network-cover.svg"))
                .andExpect(status().isOk()).andExpect(content().contentType("image/svg+xml"));
        mvc.perform(get("/api/demo/media/network-cover.svg").contextPath("/api"))
                .andExpect(status().isOk()).andExpect(content().contentType("image/svg+xml"));
        mvc.perform(get("/demo/media/unknown.svg")).andExpect(status().isNotFound());
        mvc.perform(get("/path/current")).andExpect(status().isUnauthorized());
    }

    @Test
    void loginAndAuthorizationStillBehaveAsAgreed() throws Exception {
        String mobile = randomMobile();
        String password = "D1-recheck-" + UUID.randomUUID().toString().substring(0, 8);

        mvc.perform(post("/user/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("mobile", mobile, "password", password,
                                "confirmPassword", password))))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.mobile").value(mobile));
        // 重复注册：沿用既有业务码（50010 操作失败），此处只复验「不会重复建号」。
        mvc.perform(post("/user/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("mobile", mobile, "password", password,
                                "confirmPassword", password))))
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200)));

        String token = login(mobile, password);
        assertFalse(token.isBlank());

        mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("mobile", mobile, "password", "wrong-password"))))
                .andExpect(jsonPath("$.code").value(400));
        mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("mobile", "12345", "password", password))))
                .andExpect(jsonPath("$.code").value(400));

        // 带 Token：受保护端点可用，且响应禁止缓存。
        mvc.perform(get("/user/profile").header("Token", token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(header().string("Cache-Control", "private, no-store"));
        mvc.perform(get("/agent/materials").header("Token", token)).andExpect(jsonPath("$.code").value(200));
        // 无 Token / 伪造 Token：HTTP 401 且无业务响应体。
        mvc.perform(get("/agent/materials")).andExpect(status().isUnauthorized());
        mvc.perform(get("/user/profile")).andExpect(status().isUnauthorized());
        mvc.perform(get("/user/profile").header("Token", token + "tampered")).andExpect(status().isUnauthorized());
        String otherToken = registerAndLogin();
        mvc.perform(get("/user/profile").header("Token", otherToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(org.hamcrest.Matchers.not(
                        json.readTree(mvc.perform(get("/user/profile").header("Token", token)).andReturn()
                                .getResponse().getContentAsString()).path("data").path("id").asText())));
    }

    @Test
    void jsonPersonalImportStaysPrivateAndFeedsPracticeAndMistakes() throws Exception {
        String ownerToken = registerAndLogin();
        String otherToken = registerAndLogin();
        String privateTerm = "recheck" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("courseName", "计算机网络");
        payload.put("title", "首轮复验个人题集");
        payload.put("summary", "复验用个人导入题集");
        payload.put("questions", List.of(Map.of(
                "type", "single",
                "stem", "Which protocol is reliable? " + privateTerm,
                "options", List.of("A. TCP", "B. UDP"),
                "answer", "A",
                "analysis", "TCP provides reliable transport.")));

        var imported = mvc.perform(post("/question-platform/personal-sets/import").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload)))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        String setId = json.readTree(imported.getResponse().getContentAsString()).path("data").path("setId").asText();
        assertFalse(setId.isBlank());

        mvc.perform(get("/question-platform/sets/" + setId).header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(privateTerm)));
        // 他人读取私人题集：既有实现返回 404（不暴露存在性），只要求不可读且不含内容。
        mvc.perform(get("/question-platform/sets/" + setId).header("Token", otherToken))
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200)))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(privateTerm))));
        mvc.perform(get("/question-platform/sets").header("Token", otherToken))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(privateTerm))));

        // 练习：用刚导入的个人题集创建测验并提交，重复提交复用成绩。
        var created = mvc.perform(post("/question-platform/practice").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("setId", setId))))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        JsonNode practice = json.readTree(created.getResponse().getContentAsString()).path("data");
        String sessionId = practice.path("sessionId").asText();
        JsonNode questions = practice.path("questions");
        assertFalse(sessionId.isBlank());
        assertTrue(questions.size() >= 1);
        String questionId = questions.get(0).path("questionItemId").asText();

        Map<String, Object> answers = Map.of(questionId, "B");
        var submitted = mvc.perform(post("/question-platform/practice/" + sessionId + "/submit")
                        .header("Token", ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("answers", answers))))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        JsonNode result = json.readTree(submitted.getResponse().getContentAsString()).path("data");
        JsonNode judged = result.path("answers");
        assertTrue(judged.size() >= 1);
        String answerId = judged.get(0).path("answerId").asText();
        assertFalse(answerId.isBlank());

        var repeated = mvc.perform(post("/question-platform/practice/" + sessionId + "/submit")
                        .header("Token", ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("answers", answers))))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        JsonNode repeatedResult = json.readTree(repeated.getResponse().getContentAsString()).path("data");
        assertEquals(judged.get(0).path("score").asText(), repeatedResult.path("answers").get(0).path("score").asText());

        // 错题：首次导入与重复导入返回同一 mistakeId。
        var mistake = mvc.perform(post("/question-platform/practice/answers/" + answerId + "/mistake")
                        .header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        JsonNode mistakeData = json.readTree(mistake.getResponse().getContentAsString()).path("data");
        String mistakeId = mistakeData.path("mistakeId").asText();
        assertFalse(mistakeId.isBlank());
        assertFalse(mistakeData.path("alreadyImported").asBoolean());
        var again = mvc.perform(post("/question-platform/practice/answers/" + answerId + "/mistake")
                        .header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        JsonNode againData = json.readTree(again.getResponse().getContentAsString()).path("data");
        assertEquals(mistakeId, againData.path("mistakeId").asText());
        assertTrue(againData.path("alreadyImported").asBoolean());

        // 他人不能对他人的答题导入错题（既有实现同样以 404 隐藏存在性）。
        mvc.perform(post("/question-platform/practice/answers/" + answerId + "/mistake").header("Token", otherToken))
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not(200)));

        mvc.perform(delete("/question-platform/personal-sets/" + setId).header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void noKeyFlowIsDiagnosableAndDoesNotBlockExistingFeatures() throws Exception {
        String token = registerAndLogin();
        mvc.perform(get("/agent/capabilities").header("Token", token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.modelStatus").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.data.engine").value("native"));
        mvc.perform(get("/agent/model/readiness").header("Token", token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("NOT_CONFIGURED"));
        // Account-level model settings are retired; configuration is server-only.
        mvc.perform(get("/agent/model/config").header("Token", token))
                .andExpect(status().isGone()).andExpect(jsonPath("$.code").value(41010));
        mvc.perform(post("/agent/model/config/test").header("Token", token))
                .andExpect(status().isGone()).andExpect(jsonPath("$.code").value(41010));
        mvc.perform(post("/chat/send").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("content", "构建学习画像", "mode", "profile_build"))))
                .andExpect(jsonPath("$.code").value(40911));
        // 空 Key 下资料库与识题能力查询仍可用（不因模型未配置而整体不可用）。
        mvc.perform(get("/agent/materials/capabilities").header("Token", token))
                .andExpect(jsonPath("$.code").value(200));
        mvc.perform(get("/question-platform/personal-sets/document-imports/capabilities").header("Token", token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.textConfigured").value(false))
                .andExpect(jsonPath("$.data.maxPages").value(20));
        mvc.perform(get("/health")).andExpect(jsonPath("$.code").value(200));
    }

    private String registerAndLogin() throws Exception {
        String mobile = randomMobile();
        String password = "D1-recheck-" + UUID.randomUUID().toString().substring(0, 8);
        mvc.perform(post("/user/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("mobile", mobile, "password", password,
                                "confirmPassword", password))))
                .andExpect(jsonPath("$.code").value(200));
        return login(mobile, password);
    }

    private String login(String mobile, String password) throws Exception {
        var response = mvc.perform(post("/user/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("mobile", mobile, "password", password))))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("token").asText();
    }

    private static String randomMobile() {
        Random random = new Random();
        StringBuilder mobile = new StringBuilder("1");
        mobile.append(3 + random.nextInt(7));
        for (int index = 0; index < 9; index++) {
            mobile.append(random.nextInt(10));
        }
        return mobile.toString();
    }

    @SuppressWarnings("unused")
    private static final Set<String> RESERVED = Set.of();
}
