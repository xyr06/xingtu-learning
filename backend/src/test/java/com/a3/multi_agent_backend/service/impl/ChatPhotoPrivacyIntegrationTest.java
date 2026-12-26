package com.a3.multi_agent_backend.service.impl;

import com.a3.multi_agent_backend.agent.run.StarConversationAgent;
import com.a3.multi_agent_backend.service.OssStorageService;
import com.a3.multi_agent_backend.service.PhotoQuestionImageStorageService;
import com.a3.multi_agent_backend.utils.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("demo")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./.env.photo-privacy-unused[.properties]",
        "app.upload-dir=target/chat-photo-privacy-fixtures", "agent.runtime.worker-enabled=false"
})
class ChatPhotoPrivacyIntegrationTest {
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jH1sAAAAASUVORK5CYII=");
    private static final Path LEGACY_ROOT = Path.of("target", "chat-photo-privacy-fixtures", "images");
    private static final Map<String, Object> ANSWER = Map.of(
            "question", "一加一等于几？", "answer", "二", "confidence", 0.98, "provider", "fixture");

    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @Autowired private JwtUtil jwt;
    @Autowired private ObjectMapper json;
    @Autowired private PhotoQuestionImageStorageService photos;
    @MockitoBean private StarConversationAgent models;
    @MockitoBean private OssStorageService oss;
    private final List<String> fixtureFiles = new ArrayList<>();
    private String owner;
    private String token;
    private String otherToken;

    @BeforeEach
    void setUp() {
        owner = "photo-" + id().substring(0, 14);
        token = jwt.genToken(Map.of("id", owner));
        otherToken = jwt.genToken(Map.of("id", "other-photo-owner"));
    }

    @AfterEach
    void cleanup() throws Exception {
        jdbc.update("DELETE FROM chat_photo_image WHERE user_id = ?", owner);
        jdbc.update("DELETE FROM chat_artifact WHERE user_id = ?", owner);
        jdbc.update("DELETE FROM chat_message WHERE user_id = ?", owner);
        jdbc.update("DELETE FROM chat_session WHERE user_id = ?", owner);
        for (String name : fixtureFiles) {
            jdbc.update("DELETE FROM chat_photo_legacy_image WHERE file_name = ?", name);
            Files.deleteIfExists(LEGACY_ROOT.resolve(name));
        }
    }

    @Test
    void originalIsAvailableOnlyToOwnerAndRemovedWithSession() throws Exception {
        when(models.image(startsWith("data:image/png;base64,"))).thenReturn(ANSWER);
        var result = mvc.perform(multipart("/chat/photo-qa").file(upload(PNG)).header("Token", token))
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.userMessage.artifact.payload.imageUrl").doesNotExist())
                .andReturn();
        var data = json.readTree(result.getResponse().getContentAsByteArray()).path("data");
        String id = data.path("photoQa").path("imageId").asText();
        String session = data.path("sessionId").asText();
        assertThat(id).matches("[0-9a-f]{32}");
        assertThat(data.at("/userMessage/artifact/payload/imageId").asText()).isEqualTo(id);
        String path = "/chat/photo-images/" + id;
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Token", otherToken)).andExpect(status().isNotFound());
        mvc.perform(get(path).header("Token", token)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().contentType("image/png")).andExpect(content().bytes(PNG));
        mvc.perform(get("/public/images/" + id + ".png")).andExpect(status().isNotFound());
        mvc.perform(get("/chat/messages").param("sessionId", session).header("Token", token))
                .andExpect(jsonPath("$.data[*].artifact.payload.imageId").isNotEmpty());
        deleteOwnedSession(session);
        mvc.perform(get(path).header("Token", token)).andExpect(status().isNotFound());
        assertThat(photoCount()).isZero();
        verifyNoInteractions(oss);
    }

    @Test
    void migrationProtectsExistingLocalOriginalAndDeletionKeepsItsOldUrlBlocked() throws Exception {
        String session = session();
        String oldFile = localFixture();
        String sharedFile = localFixture();
        String artifact = legacyArtifact(session, "http://old.example.test/public/images/" + oldFile);
        photos.run(null);
        String previousUrl = "/public/images/" + oldFile;
        mvc.perform(get(previousUrl)).andExpect(status().isNotFound());
        mvc.perform(get("/public/images/" + sharedFile)).andExpect(status().isOk()).andExpect(content().bytes(PNG));
        mvc.perform(get("/chat/messages").param("sessionId", session).header("Token", token))
                .andExpect(jsonPath("$.data[0].artifact.payload.imageId").value(artifact))
                .andExpect(jsonPath("$.data[0].artifact.payload.imageUrl").doesNotExist());
        String protectedUrl = "/chat/photo-images/" + artifact;
        mvc.perform(get(protectedUrl).header("Token", otherToken)).andExpect(status().isNotFound());
        mvc.perform(get(protectedUrl).header("Token", token)).andExpect(status().isOk()).andExpect(content().bytes(PNG));
        deleteOwnedSession(session);
        mvc.perform(get(previousUrl)).andExpect(status().isNotFound());
        mvc.perform(get(protectedUrl).header("Token", token)).andExpect(status().isNotFound());
        photos.cleanupDeletedLegacyImages();
        assertThat(LEGACY_ROOT.resolve(oldFile)).doesNotExist();
        assertThat(LEGACY_ROOT.resolve(sharedFile)).exists();
        assertThat(photos.blocksPublicImage(oldFile)).isTrue();
    }

    @Test
    void retriesCleanupOfHistoricallyStoredOssObjectOnlyThroughConfiguredHost() throws Exception {
        String session = session();
        String oldFile = localFixture();
        String object = "photo-qa/images/20261203/" + oldFile;
        String host = "fixture.example.test";
        String artifact = legacyArtifact(session, "https://" + host + "/" + object);
        photos.run(null);
        mvc.perform(get("/chat/photo-images/" + artifact).header("Token", token))
                .andExpect(status().isOk()).andExpect(content().bytes(PNG));
        deleteOwnedSession(session);
        photos.cleanupDeletedLegacyImages();
        verify(oss).managesHost(host);
        assertThat(LEGACY_ROOT.resolve(oldFile)).doesNotExist();
        assertThat(cleanupPending(oldFile)).isTrue();
        when(oss.managesHost(host)).thenReturn(true);
        doThrow(new IllegalStateException("fixture unavailable")).doNothing().when(oss).delete(object);
        makeCleanupDue(oldFile);
        photos.cleanupDeletedLegacyImages();
        assertThat(cleanupPending(oldFile)).isTrue();
        makeCleanupDue(oldFile);
        photos.cleanupDeletedLegacyImages();
        assertThat(cleanupPending(oldFile)).isFalse();
        verify(oss, times(2)).delete(object);
    }

    @Test
    void spoofedImageContentDoesNotReachModelOrStorage() throws Exception {
        mvc.perform(multipart("/chat/photo-qa").file(upload("<svg>not an image</svg>".getBytes()))
                        .header("Token", token)).andExpect(jsonPath("$.code").value(400));
        assertThat(photoCount()).isZero();
        verifyNoInteractions(models);
    }

    @Test
    void deletingSessionDuringPhotoModelCallPreventsOriginalFromBeingSaved() throws Exception {
        String session = session();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        when(models.image(startsWith("data:image/png;base64,"))).thenAnswer(invocation -> {
            entered.countDown();
            if (!release.await(15, TimeUnit.SECONDS)) throw new AssertionError("Fixture model timed out");
            return ANSWER;
        });
        var request = CompletableFuture.runAsync(() -> {
            try {
                mvc.perform(multipart("/chat/photo-qa").file(upload(PNG)).param("sessionId", session)
                                .header("Token", token)).andExpect(jsonPath("$.code").value(404));
            } catch (Exception error) {
                throw new IllegalStateException(error);
            }
        });
        try {
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(photoCount()).isZero();
            deleteOwnedSession(session);
        } finally {
            release.countDown();
        }
        request.get(10, TimeUnit.SECONDS);
        assertThat(photoCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM chat_artifact WHERE user_id = ?", Long.class, owner)).isZero();
    }

    private String session() {
        String session = id();
        jdbc.update("INSERT INTO chat_session(id, user_id, title) VALUES (?, ?, '图片权限测试')", session, owner);
        return session;
    }

    private String localFixture() throws Exception {
        String name = id() + ".png";
        fixtureFiles.add(name);
        Files.createDirectories(LEGACY_ROOT);
        Files.write(LEGACY_ROOT.resolve(name), PNG);
        return name;
    }

    private String legacyArtifact(String session, String url) throws Exception {
        String message = id();
        String artifact = "ART" + id().substring(0, 16).toUpperCase(Locale.ROOT);
        jdbc.update("""
                INSERT INTO chat_message(id, user_id, session_id, role, content) VALUES (?, ?, ?, 'user', '[图片]')
                """, message, owner, session);
        jdbc.update("""
                INSERT INTO chat_artifact(artifact_id, user_id, session_id, message_id,
                    artifact_type, operation_type, payload_json, status)
                VALUES (?, ?, ?, ?, 'photo_qa_image', 'upload', ?, 'draft')
                """, artifact, owner, session, message, json.writeValueAsString(Map.of("imageUrl", url)));
        return artifact;
    }

    private void deleteOwnedSession(String session) throws Exception {
        mvc.perform(delete("/chat/sessions/{id}", session).header("Token", token)).andExpect(jsonPath("$.code").value(200));
    }

    private void makeCleanupDue(String file) {
        jdbc.update("UPDATE chat_photo_legacy_image SET cleanup_after = CURRENT_TIMESTAMP WHERE file_name = ?", file);
    }

    private boolean cleanupPending(String file) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT cleanup_after IS NOT NULL FROM chat_photo_legacy_image WHERE file_name = ?", Boolean.class, file));
    }

    private long photoCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM chat_photo_image WHERE user_id = ?", Long.class, owner);
    }

    private static MockMultipartFile upload(byte[] bytes) {
        return new MockMultipartFile("file", "question.png", "image/png", bytes);
    }

    private static String id() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
