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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 账号级资料库端到端：上传、抽取、索引、列表、详情、重试、删除、检索与引用有效性。
 * 依赖隔离 MySQL 与本地文件目录；不调用任何外部供应商。
 */
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./src/test/resources/d1-materials-test.env[.properties]",
        "app.upload-dir=target/test-uploads/d1-materials",
        "agent.material.max-materials-per-user=6",
        "agent.material.model.vision=false",
        "model.qwen-long.api-key=",
        "model.qwen-vl.api-key=",
        "model.deepseek.api-key="
})
@AutoConfigureMockMvc
class AgentMaterialLibraryIntegrationTest {
    private static final String ROOT = "/agent/materials";
    private static final String UPLOAD_ROOT = "target/test-uploads/d1-materials/star-materials";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired AgentMaterialService materials;

    private String ownerToken;
    private String ownerId;
    private String otherToken;
    private String otherId;

    @BeforeEach
    void prepare() {
        ownerId = "MAT-OWNER-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        otherId = "MAT-OTHER-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        ownerToken = jwt.genToken(Map.of("id", ownerId));
        otherToken = jwt.genToken(Map.of("id", otherId));
    }

    @Test
    void uploadIndexesThenServesDetailListAndSegments() throws Exception {
        JsonNode uploaded = upload(ownerToken, "network-notes.txt", """
                传输层负责端到端的数据传输。TCP 提供面向连接的可靠传输，使用三次握手建立连接。
                网络层负责路由与转发，IP 协议提供无连接的分组传输。

                应用层包含 HTTP、DNS 等协议。
                """);
        assertEquals("PROCESSING", uploaded.path("status").asText());
        assertFalse(uploaded.path("indexReady").asBoolean());
        assertFalse(uploaded.path("quotable").asBoolean());

        JsonNode ready = waitReady(ownerToken, uploaded.path("id").asText());
        assertEquals("READY", ready.path("status").asText());
        assertTrue(ready.path("indexReady").asBoolean());
        assertTrue(ready.path("quotable").asBoolean());
        assertTrue(ready.path("segmentCount").asInt() >= 1);
        assertTrue(ready.path("charCount").asInt() > 0);
        assertNull(ready.path("failureCode").textValue());
        assertTrue(ready.path("summary").asText().contains("片段"));
        assertEquals(1, ready.path("version").asInt());
        assertFalse(ready.toString().contains("star-materials"), "响应不得暴露服务器文件路径");
        assertFalse(ready.toString().contains(UPLOAD_ROOT), "响应不得暴露服务器文件路径");

        mvc.perform(get(ROOT).header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(uploaded.path("id").asText()));

        mvc.perform(get(ROOT + "/" + uploaded.path("id").asText() + "/segments").header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.segments[0].locator", org.hamcrest.Matchers.containsString("片段")))
                .andExpect(jsonPath("$.data.segments[0].contentHash").isString());
    }

    @Test
    void retrievalIsScopedToOwnerAndReturnsLocators() throws Exception {
        JsonNode ready = waitReady(ownerToken, upload(ownerToken, "tcp.txt", """
                TCP 三次握手：客户端发送 SYN，服务端回复 SYN+ACK，客户端再发送 ACK。
                TCP 使用滑动窗口进行流量控制，避免发送方压垮接收方。
                """).path("id").asText());

        var response = mvc.perform(post(ROOT + "/retrieval").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "三次握手 过程", "topK", 3))))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("OK"))
                .andExpect(jsonPath("$.data.readyMaterials").value(1))
                .andReturn();
        JsonNode data = json.readTree(response.getResponse().getContentAsString()).path("data");
        JsonNode hit = data.path("hits").get(0);
        assertEquals(ready.path("id").asText(), hit.path("materialId").asText());
        assertTrue(hit.path("sourceId").asText().startsWith("material-segment:"));
        assertEquals(64, hit.path("contentHash").asText().length());
        assertTrue(hit.path("text").asText().contains("三次握手"));
        assertTrue(hit.path("score").asDouble() > 0);
        assertFalse(hit.path("locator").asText().isBlank());

        mvc.perform(post(ROOT + "/retrieval").header("Token", ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "完全不相关的量子计算问题"))))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("NO_MATCH"));

        mvc.perform(post(ROOT + "/retrieval").header("Token", otherToken).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "三次握手"))))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("NO_READY_MATERIAL"))
                .andExpect(jsonPath("$.data.hits.length()").value(0));
    }

    @Test
    void citationValidationTracksVersionsAndDeletion() throws Exception {
        String firstId = upload(ownerToken, "v1.txt", "第一版内容：RIP 使用距离向量算法计算路由。").path("id").asText();
        JsonNode first = waitReady(ownerToken, firstId);
        JsonNode firstSegment = segmentOf(ownerToken, firstId);

        mvc.perform(post(ROOT + "/citations/validate").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(citation(firstId, first, firstSegment))))))
                .andExpect(jsonPath("$.data.allValid").value(true))
                .andExpect(jsonPath("$.data.results[0].status").value("VALID"));

        mvc.perform(post(ROOT + "/citations/validate").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(Map.of(
                                "materialId", firstId,
                                "segmentId", firstSegment.path("id").asLong(),
                                "contentHash", "0".repeat(64),
                                "version", 1))))))
                .andExpect(jsonPath("$.data.allValid").value(false))
                .andExpect(jsonPath("$.data.results[0].status").value("CONTENT_CHANGED"));

        mvc.perform(post(ROOT + "/citations/validate").header("Token", otherToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(citation(firstId, first, firstSegment))))))
                .andExpect(jsonPath("$.data.results[0].status").value("NOT_OWNED"));

        String secondId = upload(ownerToken, "v2.txt", "第二版内容：OSPF 使用链路状态算法计算路由。", firstId)
                .path("id").asText();
        waitReady(ownerToken, secondId);
        mvc.perform(get(ROOT + "/" + firstId).header("Token", ownerToken))
                .andExpect(jsonPath("$.data.status").value("SUPERSEDED"))
                .andExpect(jsonPath("$.data.supersededBy").value(secondId));
        mvc.perform(post(ROOT + "/citations/validate").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(citation(firstId, first, firstSegment))))))
                .andExpect(jsonPath("$.data.results[0].status").value("VERSION_SUPERSEDED"));

        JsonNode second = waitReady(ownerToken, secondId);
        JsonNode secondSegment = segmentOf(ownerToken, secondId);
        Map<String, Object> secondCitation = citation(secondId, second, secondSegment);
        mvc.perform(delete(ROOT + "/" + secondId).header("Token", ownerToken)).andExpect(jsonPath("$.code").value(200));
        mvc.perform(post(ROOT + "/citations/validate").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(secondCitation)))))
                .andExpect(jsonPath("$.data.allValid").value(false))
                .andExpect(jsonPath("$.data.results[0].status").value("WITHDRAWN"));
        mvc.perform(post(ROOT + "/citations/validate").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(Map.of(
                                "materialId", "MAT00000000000000000000",
                                "segmentId", 1,
                                "contentHash", "a".repeat(64),
                                "version", 1))))))
                .andExpect(jsonPath("$.data.results[0].status").value("MATERIAL_NOT_FOUND"));
    }

    @Test
    void duplicateUploadIsIdempotentAndReplaceCreatesNewVersion() throws Exception {
        String content = "重复上传验证：同一份内容不应产生两条可引用资料。";
        JsonNode first = upload(ownerToken, "same.txt", content);
        waitReady(ownerToken, first.path("id").asText());
        JsonNode duplicate = upload(ownerToken, "same.txt", content);
        assertEquals(first.path("id").asText(), duplicate.path("id").asText());
        assertTrue(duplicate.path("duplicate").asBoolean());
        mvc.perform(get(ROOT).header("Token", ownerToken)).andExpect(jsonPath("$.data.total").value(1));

        JsonNode replaced = upload(ownerToken, "same-v2.txt", content + " 补充说明。", first.path("id").asText());
        assertEquals(2, replaced.path("version").asInt());
        assertEquals(first.path("id").asText(), replaced.path("replacesId").asText());
        JsonNode ready = waitReady(ownerToken, replaced.path("id").asText());
        assertEquals("READY", ready.path("status").asText());
        mvc.perform(get(ROOT + "?status=READY").header("Token", ownerToken))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(replaced.path("id").asText()));
        mvc.perform(get(ROOT + "?status=SUPERSEDED").header("Token", ownerToken))
                .andExpect(jsonPath("$.data.total").value(1));
    }

    @Test
    void badFileFailsWithStableCodeAndCanBeRetried() throws Exception {
        JsonNode failed = waitReady(ownerToken, uploadBytes(ownerToken, "broken.docx",
                new byte[]{1, 2, 3, 4}, "application/octet-stream").path("id").asText());
        assertEquals("FAILED", failed.path("status").asText());
        assertEquals("CORRUPT_FILE", failed.path("failureCode").asText());
        assertFalse(failed.path("failureMessage").asText().isBlank());
        assertFalse(failed.path("quotable").asBoolean());

        mvc.perform(post(ROOT + "/" + failed.path("id").asText() + "/retry").header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200));
        JsonNode retried = waitReady(ownerToken, failed.path("id").asText());
        assertEquals("FAILED", retried.path("status").asText());
        assertEquals("CORRUPT_FILE", retried.path("failureCode").asText());

        JsonNode ready = waitReady(ownerToken, upload(ownerToken, "ok.txt", "可检索内容：TCP 与 UDP 的区别。").path("id").asText());
        mvc.perform(post(ROOT + "/" + ready.path("id").asText() + "/retry").header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(40921));
    }

    @Test
    void crossAccountAccessIsRejectedWithoutLeaks() throws Exception {
        String id = waitReady(ownerToken, upload(ownerToken, "private.txt", "私有内容：只有本人可以检索 BGP 邻居关系。")
                .path("id").asText()).path("id").asText();
        mvc.perform(get(ROOT + "/" + id).header("Token", otherToken)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(get(ROOT + "/" + id + "/segments").header("Token", otherToken))
                .andExpect(jsonPath("$.code").value(403));
        mvc.perform(post(ROOT + "/" + id + "/retry").header("Token", otherToken))
                .andExpect(jsonPath("$.code").value(403));
        mvc.perform(delete(ROOT + "/" + id).header("Token", otherToken)).andExpect(jsonPath("$.code").value(403));
        mvc.perform(get(ROOT).header("Token", otherToken)).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(ROOT).header("Token", otherToken)).andExpect(content().string(
                org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("私有内容"))));
        mvc.perform(get(ROOT + "/" + id)).andExpect(status().isUnauthorized());
    }

    @Test
    void unsupportedOversizeAndMissingFieldsAreRejected() throws Exception {
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "legacy.doc", "application/msword",
                        new byte[]{1, 2, 3})).header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(40031));
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "archive.exe", "application/octet-stream",
                        new byte[]{1, 2, 3})).header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(40031));
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "big.txt", "text/plain",
                        new byte[25 * 1024 * 1024 + 1])).header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(40032));
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]))
                        .header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(400));
        mvc.perform(post(ROOT + "/retrieval").header("Token", ownerToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.code").value(400));
        mvc.perform(get(ROOT + "/MAT00000000000000000000").header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(404));
        mvc.perform(get(ROOT + "/not-an-id").header("Token", ownerToken)).andExpect(jsonPath("$.code").value(404));
    }

    @Test
    void quotaPerAccountIsEnforced() throws Exception {
        for (int index = 0; index < 6; index++) {
            upload(ownerToken, "quota-" + index + ".txt", "配额测试内容第 " + index + " 份。");
        }
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "quota-6.txt", "text/plain",
                        "第七份资料超出账号配额。".getBytes(StandardCharsets.UTF_8))).header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(40032));
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "quota-other.txt", "text/plain",
                        "另一个账号不受影响。".getBytes(StandardCharsets.UTF_8))).header("Token", otherToken))
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void interruptedProcessingIsRecoveredOnRestartAndRetryable() throws Exception {
        String id = waitReady(ownerToken, upload(ownerToken, "recover.txt", "重启恢复测试：OSI 七层模型。")
                .path("id").asText()).path("id").asText();
        jdbc.update("DELETE FROM agent_material_segment WHERE user_id=? AND material_id=?", ownerId, id);
        jdbc.update("UPDATE agent_material SET status='PROCESSING' WHERE user_id=? AND id=?", ownerId, id);
        assertTrue(materials.recoverInterrupted() >= 1);

        JsonNode recovered = read(ownerToken, id);
        assertEquals("FAILED", recovered.path("status").asText());
        assertEquals("INTERRUPTED", recovered.path("failureCode").asText());

        mvc.perform(post(ROOT + "/" + id + "/retry").header("Token", ownerToken)).andExpect(jsonPath("$.code").value(200));
        assertEquals("READY", waitReady(ownerToken, id).path("status").asText());

        Path file = Path.of(UPLOAD_ROOT, ownerId, id + ".txt");
        assertTrue(Files.isRegularFile(file), "重试必须仍能找到原文件");
        Files.delete(file);
        jdbc.update("DELETE FROM agent_material_segment WHERE user_id=? AND material_id=?", ownerId, id);
        jdbc.update("UPDATE agent_material SET status='FAILED', failure_code='INTERRUPTED' WHERE user_id=? AND id=?",
                ownerId, id);
        mvc.perform(post(ROOT + "/" + id + "/retry").header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(40921));
    }

    @Test
    void deletionRemovesSegmentsAndSourceFile() throws Exception {
        String id = waitReady(ownerToken, upload(ownerToken, "delete-me.txt", "删除测试：DNS 递归查询过程。")
                .path("id").asText()).path("id").asText();
        Path file = Path.of(UPLOAD_ROOT, ownerId, id + ".txt");
        assertTrue(Files.isRegularFile(file));
        mvc.perform(delete(ROOT + "/" + id).header("Token", ownerToken)).andExpect(jsonPath("$.code").value(200));
        assertFalse(Files.exists(file), "删除资料必须同时删除源文件");
        assertEquals(0, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_material_segment WHERE user_id=? AND material_id=?", Integer.class, ownerId, id));
        mvc.perform(get(ROOT + "/" + id).header("Token", ownerToken)).andExpect(jsonPath("$.code").value(404));
        mvc.perform(get(ROOT).header("Token", ownerToken)).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(post(ROOT + "/retrieval").header("Token", ownerToken).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "DNS 递归查询"))))
                .andExpect(jsonPath("$.data.status").value("NO_READY_MATERIAL"));
    }

    @Test
    void capabilitiesDescribeTheContractWithoutSecrets() throws Exception {
        mvc.perform(get(ROOT + "/capabilities").header("Token", ownerToken))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.extensions[0]").value("pdf"))
                .andExpect(jsonPath("$.data.extensions[1]").value("pptx"))
                .andExpect(jsonPath("$.data.maxBytes").isNumber())
                .andExpect(jsonPath("$.data.ocrSupported").value(false))
                .andExpect(jsonPath("$.data.statuses[0]").value("PROCESSING"));
        mvc.perform(get(ROOT + "/capabilities")).andExpect(status().isUnauthorized());
    }

    private JsonNode read(String token, String id) throws Exception {
        var response = mvc.perform(get(ROOT + "/" + id).header("Token", token))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data");
    }

    private JsonNode segmentOf(String token, String id) throws Exception {
        var response = mvc.perform(get(ROOT + "/" + id + "/segments").header("Token", token))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data").path("segments").get(0);
    }

    private Map<String, Object> citation(String id, JsonNode material, JsonNode segment) {
        return Map.of("materialId", id, "segmentId", segment.path("id").asLong(),
                "contentHash", segment.path("contentHash").asText(), "version", material.path("version").asInt());
    }

    private JsonNode upload(String token, String name, String content) throws Exception {
        return upload(token, name, content, null);
    }

    private JsonNode upload(String token, String name, String content, String replaceOf) throws Exception {
        return uploadBytes(token, name, content.getBytes(StandardCharsets.UTF_8), "text/plain", replaceOf);
    }

    private JsonNode uploadBytes(String token, String name, byte[] bytes, String contentType) throws Exception {
        return uploadBytes(token, name, bytes, contentType, null);
    }

    private JsonNode uploadBytes(String token, String name, byte[] bytes, String contentType, String replaceOf)
            throws Exception {
        var request = multipart(ROOT).file(new MockMultipartFile("file", name, contentType, bytes)).header("Token", token);
        if (replaceOf != null) {
            request = request.param("replaceOf", replaceOf);
        }
        var response = mvc.perform(request).andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data");
    }

    private JsonNode waitReady(String token, String id) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            JsonNode data = read(token, id);
            if (!Set.of("PROCESSING").contains(data.path("status").asText())) {
                return data;
            }
            Thread.sleep(50);
        }
        fail("资料处理未在预期时间内结束");
        return null;
    }
}
