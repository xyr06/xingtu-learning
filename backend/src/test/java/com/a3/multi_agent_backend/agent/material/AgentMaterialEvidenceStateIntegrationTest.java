package com.a3.multi_agent_backend.agent.material;

import com.a3.multi_agent_backend.utils.JwtUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * C2 证据语义定稿：一次调用即可区分「账号空库 / 索引中 / 只有失败资料 / 有资料但缺证 / 有证据」。
 * 兼容性：status 仍保持 D1 的 OK / NO_MATCH / NO_READY_MATERIAL 三态。
 */
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./src/test/resources/d1-materials-test.env[.properties]",
        "app.upload-dir=target/test-uploads/d2-evidence",
        "agent.material.repair-on-startup=false",
        "model.deepseek.api-key="
})
@AutoConfigureMockMvc
class AgentMaterialEvidenceStateIntegrationTest {
    private static final String ROOT = "/agent/materials";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate jdbc;

    private String token;
    private String userId;

    @BeforeEach
    void prepare() {
        userId = "EVD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        token = jwt.genToken(Map.of("id", userId));
    }

    @Test
    void emptyLibraryIsDistinguishedFromIndexingAndFailure() throws Exception {
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "TCP 三次握手"))))
                .andExpect(jsonPath("$.data.status").value("NO_READY_MATERIAL"))
                .andExpect(jsonPath("$.data.libraryState").value("EMPTY"))
                .andExpect(jsonPath("$.data.evidenceState").value("EVIDENCE_UNAVAILABLE"))
                .andExpect(jsonPath("$.data.readyMaterials").value(0));

        insertMaterial("PROCESSING", null);
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "TCP 三次握手"))))
                .andExpect(jsonPath("$.data.status").value("NO_READY_MATERIAL"))
                .andExpect(jsonPath("$.data.libraryState").value("INDEXING"))
                .andExpect(jsonPath("$.data.processingMaterials").value(1));

        jdbc.update("UPDATE agent_material SET status='FAILED', failure_code='NO_TEXT_FOUND' WHERE user_id=?",
                userId);
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "TCP 三次握手"))))
                .andExpect(jsonPath("$.data.status").value("NO_READY_MATERIAL"))
                .andExpect(jsonPath("$.data.libraryState").value("FAILED"))
                .andExpect(jsonPath("$.data.failedMaterials").value(1));
    }

    @Test
    void readyLibraryDistinguishesGroundedFromMissingEvidence() throws Exception {
        String id = waitReady(upload("tcp.txt", "TCP 三次握手建立连接：SYN、SYN+ACK、ACK。").path("id").asText())
                .path("id").asText();

        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "三次握手", "topK", 3))))
                .andExpect(jsonPath("$.data.status").value("OK"))
                .andExpect(jsonPath("$.data.libraryState").value("READY"))
                .andExpect(jsonPath("$.data.evidenceState").value("GROUNDED"))
                .andExpect(jsonPath("$.data.readyMaterials").value(1))
                .andExpect(jsonPath("$.data.hits[0].materialId").value(id));

        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "量子计算纠错码"))))
                .andExpect(jsonPath("$.data.status").value("NO_MATCH"))
                .andExpect(jsonPath("$.data.libraryState").value("READY"))
                .andExpect(jsonPath("$.data.evidenceState").value("NO_EVIDENCE"))
                .andExpect(jsonPath("$.data.hits.length()").value(0));
    }

    @Test
    void citationBatchCarriesWithheldMessageOnlyWhenInvalid() throws Exception {
        String id = waitReady(upload("dns.txt", "DNS 递归查询由本地域名服务器代为查询。").path("id").asText())
                .path("id").asText();
        var segments = mvc.perform(get(ROOT + "/" + id + "/segments").header("Token", token)).andReturn();
        JsonNode segment = json.readTree(segments.getResponse().getContentAsString())
                .path("data").path("segments").get(0);
        Map<String, Object> valid = Map.of("materialId", id, "segmentId", segment.path("id").asLong(),
                "contentHash", segment.path("contentHash").asText(), "version", 1);

        mvc.perform(post(ROOT + "/citations/validate").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(valid)))))
                .andExpect(jsonPath("$.data.allValid").value(true))
                .andExpect(jsonPath("$.data.status").value("VALID"))
                .andExpect(jsonPath("$.data.message").value(org.hamcrest.Matchers.nullValue()));

        mvc.perform(post(ROOT + "/citations/validate").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(Map.of(
                                "materialId", id, "segmentId", segment.path("id").asLong(),
                                "contentHash", "f".repeat(64), "version", 1))))))
                .andExpect(jsonPath("$.data.allValid").value(false))
                .andExpect(jsonPath("$.data.status").value("content_changed"))
                .andExpect(jsonPath("$.data.message").value(org.hamcrest.Matchers.containsString("重新提问")));
    }

    private void insertMaterial(String status, String failureCode) {
        jdbc.update("""
                INSERT INTO agent_material (id, user_id, file_name, file_ext, byte_size, checksum, title, version,
                    status, failure_code)
                VALUES (?, ?, 'synthetic.txt', 'txt', 10, ?, 'synthetic', 1, ?, ?)
                """, "MAT" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(),
                userId, "2".repeat(64), status, failureCode);
    }

    private JsonNode upload(String name, String content) throws Exception {
        var response = mvc.perform(multipart(ROOT)
                        .file(new MockMultipartFile("file", name, "text/plain", content.getBytes(StandardCharsets.UTF_8)))
                        .header("Token", token))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data");
    }

    private JsonNode waitReady(String id) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            var response = mvc.perform(get(ROOT + "/" + id).header("Token", token)).andReturn();
            JsonNode data = json.readTree(response.getResponse().getContentAsString()).path("data");
            if (!Set.of("PROCESSING").contains(data.path("status").asText())) {
                return data;
            }
            Thread.sleep(50);
        }
        fail("资料处理未在预期时间内结束");
        return null;
    }
}
