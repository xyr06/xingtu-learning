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
 * D2 资料版本一致性：新版本就绪前旧版本保持可检索、可引用；
 * 就绪后在同一事务边界切换；失败、重启、并行、替换期间删除、满配额原位替换都只留一条有效链。
 */
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./src/test/resources/d1-materials-test.env[.properties]",
        "app.upload-dir=target/test-uploads/d2-versions",
        "agent.material.max-materials-per-user=3",
        "agent.material.repair-on-startup=false",
        "model.qwen-long.api-key=",
        "model.deepseek.api-key="
})
@AutoConfigureMockMvc
class AgentMaterialVersionChainIntegrationTest {
    private static final String ROOT = "/agent/materials";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate jdbc;
    @Autowired AgentMaterialService materials;

    private String token;
    private String userId;

    @BeforeEach
    void prepare() {
        userId = "VER-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        token = jwt.genToken(Map.of("id", userId));
    }

    @Test
    void failedReplacementKeepsOldVersionCitable() throws Exception {
        String oldId = waitReady(upload("v1.txt", "第一版：TCP 三次握手建立可靠连接。", null).path("id").asText())
                .path("id").asText();
        JsonNode oldSegment = segmentOf(oldId);
        Map<String, Object> oldCitation = citation(oldId, 1, oldSegment);

        JsonNode failed = waitReady(uploadBytes("broken.docx", new byte[]{1, 2, 3}, oldId).path("id").asText());
        assertEquals("FAILED", failed.path("status").asText());
        assertEquals("CORRUPT_FILE", failed.path("failureCode").asText());

        JsonNode oldDetail = detail(oldId);
        assertEquals("READY", oldDetail.path("status").asText(), "新版本失败时旧版本必须保持就绪");
        assertTrue(oldDetail.path("quotable").asBoolean());
        assertTrue(oldDetail.path("supersededBy").isNull(), "未切换前不得写 supersededBy");
        assertEquals("FAILED", oldDetail.path("replacement").path("status").asText());

        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "三次握手"))))
                .andExpect(jsonPath("$.data.status").value("OK"))
                .andExpect(jsonPath("$.data.hits[0].materialId").value(oldId));
        mvc.perform(post(ROOT + "/citations/validate").header("Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(oldCitation)))))
                .andExpect(jsonPath("$.data.allValid").value(true))
                .andExpect(jsonPath("$.data.results[0].status").value("VALID"));

        // 失败版本不占版本号：下一次替换从链上下一个版本号继续。
        JsonNode retried = waitReady(upload("v2.txt", "第二版：TCP 使用滑动窗口做流量控制。", oldId)
                .path("id").asText());
        assertEquals("READY", retried.path("status").asText());
        assertEquals(3, retried.path("version").asInt(), "链上已有 v1、v2(失败)，新版本应为 v3");
        assertEquals("SUPERSEDED", detail(oldId).path("status").asText());
    }

    @Test
    void replacementSwitchesAtomicallyOnlyAfterNewVersionIsReady() throws Exception {
        String oldId = waitReady(upload("v1.txt", "旧版本内容：RIP 使用距离向量算法。", null).path("id").asText())
                .path("id").asText();
        JsonNode oldSegment = segmentOf(oldId);
        assertEquals(1, (int) jdbc.queryForObject(
                "SELECT segment_count FROM agent_material WHERE id=?", Integer.class, oldId));

        // 用一条确定性的在途替换验证「新版本未就绪时旧版本仍可用」。
        String pendingId = syntheticMaterialId();
        jdbc.update("""
                INSERT INTO agent_material (id, user_id, file_name, file_ext, byte_size, checksum, title, version,
                    status, replaces_id, failure_message)
                VALUES (?, ?, 'pending.txt', 'txt', 10, ?, 'pending', 2, 'PROCESSING', ?, '在途')
                """, pendingId, userId, "0".repeat(64), oldId);
        JsonNode during = detail(oldId);
        assertEquals("READY", during.path("status").asText());
        assertEquals("PROCESSING", during.path("replacement").path("status").asText());
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "距离向量"))))
                .andExpect(jsonPath("$.data.hits[0].materialId").value(oldId));
        jdbc.update("DELETE FROM agent_material WHERE id=?", pendingId);

        // 真实替换：就绪后才切换。
        String newId = waitReady(upload("v2.txt", "新版本内容：OSPF 使用链路状态算法计算路由。", oldId)
                .path("id").asText()).path("id").asText();
        JsonNode after = detail(oldId);
        assertEquals("SUPERSEDED", after.path("status").asText());
        assertEquals(newId, after.path("supersededBy").asText());
        assertEquals(0, after.path("segmentCount").asInt(), "被替换版本的片段计数必须归零，界面不能把旧计数标成仍可用");
        assertEquals(0, after.path("charCount").asInt());
        assertFalse(after.path("quotable").asBoolean());
        assertEquals(0, (int) jdbc.queryForObject(
                "SELECT COUNT(*) FROM agent_material_segment WHERE material_id=?", Integer.class, oldId),
                "切换后旧片段必须清除，不能留下孤儿片段");
        mvc.perform(post(ROOT + "/citations/validate").header("Token", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("citations", List.of(citation(oldId, 1, oldSegment))))))
                .andExpect(jsonPath("$.data.allValid").value(false))
                .andExpect(jsonPath("$.data.results[0].status").value("VERSION_SUPERSEDED"));
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "链路状态"))))
                .andExpect(jsonPath("$.data.hits[0].materialId").value(newId));

        // 已切换的旧资料不能再被替换（避免分叉）。
        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "v3.txt", "text/plain",
                        "第三次内容".getBytes(StandardCharsets.UTF_8)))
                        .param("replaceOf", oldId).header("Token", token))
                .andExpect(jsonPath("$.code").value(40921));
    }

    @Test
    void parallelReplacementIsRejectedWhileOneIsInFlight() throws Exception {
        String oldId = waitReady(upload("v1.txt", "并行替换测试：BGP 邻居建立过程。", null).path("id").asText())
                .path("id").asText();
        // 直接写入一条在途替换，模拟新版本仍在处理中。
        jdbc.update("""
                INSERT INTO agent_material (id, user_id, file_name, file_ext, byte_size, checksum, title, version,
                    status, replaces_id, failure_message)
                VALUES (?, ?, 'pending.txt', 'txt', 10, ?, 'pending', 2, 'PROCESSING', ?, '在途')
                """, syntheticMaterialId(), userId, "0".repeat(64), oldId);

        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "v2.txt", "text/plain",
                        "第二个替换".getBytes(StandardCharsets.UTF_8)))
                        .param("replaceOf", oldId).header("Token", token))
                .andExpect(jsonPath("$.code").value(40921))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("在途替换")));
        assertEquals("READY", detail(oldId).path("status").asText());
    }

    @Test
    void deletingOldVersionWhileReplacementInFlightLeavesExactlyOneUsableVersion() throws Exception {
        String oldId = waitReady(upload("v1.txt", "替换期间删除：DNS 递归查询。", null).path("id").asText())
                .path("id").asText();
        String newId = upload("v2.txt", "新内容：DNS 迭代查询与缓存。", oldId).path("id").asText();
        // 与在途索引短暂锁冲突时按契约返回 40921，允许重试（不暴露 5xx）。
        int code = 0;
        for (int attempt = 0; attempt < 20; attempt++) {
            var response = mvc.perform(delete(ROOT + "/" + oldId).header("Token", token)).andReturn();
            code = json.readTree(response.getResponse().getContentAsString()).path("code").asInt();
            if (code == 200) {
                break;
            }
            assertEquals(40921, code, "删除只允许返回成功或可重试冲突");
            Thread.sleep(50);
        }
        assertEquals(200, code);

        JsonNode ready = waitReady(newId);
        assertEquals("READY", ready.path("status").asText());
        assertEquals(oldId, ready.path("replacesId").asText());
        // 旧版本已是墓碑，不会被切换逻辑改回 SUPERSEDED。
        String oldStatus = jdbc.queryForObject("SELECT status FROM agent_material WHERE id=?", String.class, oldId);
        assertEquals("DELETED", oldStatus);
        mvc.perform(get(ROOT + "/" + oldId).header("Token", token)).andExpect(jsonPath("$.code").value(404));
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "递归查询"))))
                .andExpect(jsonPath("$.data.status").value("OK"))
                .andExpect(jsonPath("$.data.hits[0].materialId").value(newId));
    }

    @Test
    void legacySupersededVersionIsRepairedAndCitableAgain() throws Exception {
        String oldId = waitReady(upload("legacy.txt", "遗留状态修复：ARP 地址解析协议。", null).path("id").asText())
                .path("id").asText();
        // 复现 D1 遗留状态：旧版本被置 SUPERSEDED、segment_count 清零，但替代版本失败。
        String brokenId = syntheticMaterialId();
        jdbc.update("""
                INSERT INTO agent_material (id, user_id, file_name, file_ext, byte_size, checksum, title, version,
                    status, failure_code, replaces_id)
                VALUES (?, ?, 'broken.docx', 'docx', 3, ?, 'broken', 2, 'FAILED', 'CORRUPT_FILE', ?)
                """, brokenId, userId, "1".repeat(64), oldId);
        jdbc.update("UPDATE agent_material SET status='SUPERSEDED', superseded_by=?, segment_count=0 WHERE id=?",
                brokenId, oldId);
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "ARP"))))
                .andExpect(jsonPath("$.data.status").value("NO_READY_MATERIAL"));

        Map<String, Object> repair = materials.repairLegacyReplacements();
        assertEquals(1, repair.get("restored"));
        JsonNode repaired = detail(oldId);
        assertEquals("READY", repaired.path("status").asText());
        assertTrue(repaired.path("supersededBy").isNull());
        assertTrue(repaired.path("segmentCount").asInt() > 0);
        mvc.perform(post(ROOT + "/retrieval").header("Token", token).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("question", "地址解析"))))
                .andExpect(jsonPath("$.data.status").value("OK"))
                .andExpect(jsonPath("$.data.hits[0].materialId").value(oldId));
        // 幂等：再跑一次不改变结果。
        Map<String, Object> again = materials.repairLegacyReplacements();
        assertEquals(0, again.get("restored"));
    }

    @Test
    void inPlaceReplacementWorksAtQuotaLimit() throws Exception {
        String first = waitReady(upload("q1.txt", "配额测试内容一：物理层编码。", null).path("id").asText())
                .path("id").asText();
        upload("q2.txt", "配额测试内容二：数据链路层帧。", null);
        upload("q3.txt", "配额测试内容三：网络层分组。", null);

        mvc.perform(multipart(ROOT).file(new MockMultipartFile("file", "q4.txt", "text/plain",
                        "第四份资料超出配额".getBytes(StandardCharsets.UTF_8))).header("Token", token))
                .andExpect(jsonPath("$.code").value(40032));

        JsonNode replaced = waitReady(upload("q1-v2.txt", "配额内的原位替换：物理层编码与调制。", first)
                .path("id").asText());
        assertEquals("READY", replaced.path("status").asText());
        assertEquals("SUPERSEDED", detail(first).path("status").asText());
        mvc.perform(get(ROOT).header("Token", token)).andExpect(jsonPath("$.data.total").value(4));
    }

    /** 与线上格式一致的资料 ID，按运行唯一，避免复用上一次运行留下的行。 */
    private static String syntheticMaterialId() {
        return "MAT" + UUID.randomUUID().toString().replace("-", "").substring(0, 20).toUpperCase(java.util.Locale.ROOT);
    }

    private JsonNode detail(String id) throws Exception {        var response = mvc.perform(get(ROOT + "/" + id).header("Token", token))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data");
    }

    private JsonNode segmentOf(String id) throws Exception {
        var response = mvc.perform(get(ROOT + "/" + id + "/segments").header("Token", token))
                .andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data").path("segments").get(0);
    }

    private Map<String, Object> citation(String id, int version, JsonNode segment) {
        return Map.of("materialId", id, "segmentId", segment.path("id").asLong(),
                "contentHash", segment.path("contentHash").asText(), "version", version);
    }

    private JsonNode upload(String name, String content, String replaceOf) throws Exception {
        return uploadBytes(name, content.getBytes(StandardCharsets.UTF_8), replaceOf);
    }

    private JsonNode uploadBytes(String name, byte[] bytes, String replaceOf) throws Exception {
        var request = multipart(ROOT).file(new MockMultipartFile("file", name, "application/octet-stream", bytes))
                .header("Token", token);
        if (replaceOf != null) {
            request = request.param("replaceOf", replaceOf);
        }
        var response = mvc.perform(request).andExpect(jsonPath("$.code").value(200)).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).path("data");
    }

    private JsonNode waitReady(String id) throws Exception {
        for (int attempt = 0; attempt < 200; attempt++) {
            JsonNode data = detail(id);
            if (!Set.of("PROCESSING").contains(data.path("status").asText())) {
                return data;
            }
            Thread.sleep(50);
        }
        fail("资料处理未在预期时间内结束");
        return null;
    }
}
