package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.utils.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 题库图片归属与可见性（D2）：私人题集图片仅本人可读，公开题集图片保持匿名可读。
 */
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./src/test/resources/d1-materials-test.env[.properties]",
        "app.upload-dir=target/test-uploads/d2-images",
        "app.admin.enabled=false",
        "model.deepseek.api-key="
})
@AutoConfigureMockMvc
class QuestionImageVisibilityIntegrationTest {
    /** 1x1 透明 PNG，仅用于让图片路由能返回真实文件。 */
    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;
    @Autowired JdbcTemplate jdbc;

    private String ownerId;
    private String ownerToken;
    private String otherToken;

    @BeforeEach
    void prepare() {
        ownerId = "IMGOWNER-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        ownerToken = jwt.genToken(Map.of("id", ownerId));
        otherToken = jwt.genToken(Map.of("id", "IMGOTHER-" + UUID.randomUUID().toString().substring(0, 8)));
    }

    @Test
    void privateSetImageIsOnlyVisibleToItsOwner() throws Exception {
        String imageId = "IMG" + randomAlphanumeric(16);
        String setId = "SET" + randomAlphanumeric(16);
        String itemId = "Q" + randomAlphanumeric(16);
        jdbc.update("""
                INSERT INTO question_set (set_id, user_id, course_name, title, scope, parse_status)
                VALUES (?, ?, '计算机网络', '私人题集', 'mine', 'parsed')
                """, setId, ownerId);
        jdbc.update("""
                INSERT INTO question_item (question_item_id, set_id, user_id, course_name, stem)
                VALUES (?, ?, ?, '计算机网络', '带图题目')
                """, itemId, setId, ownerId);
        jdbc.update("""
                INSERT INTO question_image (image_id, question_item_id, image_url)
                VALUES (?, ?, CONCAT('/question-platform/question-images/', ?, '.png'))
                """, imageId, itemId, imageId);
        writeImage(imageId);

        // 未登录：401，且不返回图片
        mvc.perform(get("/question-platform/question-images/" + imageId)).andExpect(status().isUnauthorized());
        // 他人：403
        mvc.perform(get("/question-platform/question-images/" + imageId).header("Token", otherToken))
                .andExpect(status().isForbidden());
        // 本人：200，且禁止共享缓存
        mvc.perform(get("/question-platform/question-images/" + imageId).header("Token", ownerToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"));
        // 伪造 Token 视为未登录
        mvc.perform(get("/question-platform/question-images/" + imageId).header("Token", ownerToken + "x"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void publicSetImageStaysAnonymousButUnknownImagesAre404() throws Exception {
        String imageId = "IMG" + randomAlphanumeric(16);
        String setId = "SET" + randomAlphanumeric(16);
        String itemId = "Q" + randomAlphanumeric(16);
        jdbc.update("""
                INSERT INTO question_set (set_id, course_name, title, scope, parse_status)
                VALUES (?, '计算机网络', '公开题集', 'public', 'parsed')
                """, setId);
        jdbc.update("""
                INSERT INTO question_item (question_item_id, set_id, user_id, course_name, stem)
                VALUES (?, ?, NULL, '计算机网络', '公开带图题目')
                """, itemId, setId);
        jdbc.update("""
                INSERT INTO question_image (image_id, question_item_id, image_url)
                VALUES (?, ?, CONCAT('/question-platform/question-images/', ?, '.png'))
                """, imageId, itemId, imageId);
        writeImage(imageId);

        mvc.perform(get("/question-platform/question-images/" + imageId))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("public")));
        mvc.perform(get("/question-platform/question-images/IMG0000000000000000"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/question-platform/question-images/bad-id")).andExpect(status().isBadRequest());
    }

    @Test
    void imagesLinkedOnlyToPublicMaterialsStayAnonymous() throws Exception {
        String imageId = "IMG" + randomAlphanumeric(16);
        String materialId = "MAT" + randomAlphanumeric(16);
        jdbc.update("""
                INSERT INTO resource_material (material_id, course_name, title, material_type, source_type, parse_status)
                VALUES (?, '计算机网络', '公开资料', 'pdf', 'admin_upload', 'parsed')
                """, materialId);
        jdbc.update("""
                INSERT INTO question_image (image_id, material_id, image_url)
                VALUES (?, ?, CONCAT('/question-platform/question-images/', ?, '.png'))
                """, imageId, materialId, imageId);
        writeImage(imageId);

        mvc.perform(get("/question-platform/question-images/" + imageId))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("public")));
    }

    @Test
    void imagesLinkedToPrivateSetMaterialRequireTheOwner() throws Exception {
        String imageId = "IMG" + randomAlphanumeric(16);
        String materialId = "MAT" + randomAlphanumeric(16);
        String setId = "SET" + randomAlphanumeric(16);
        jdbc.update("""
                INSERT INTO question_set (set_id, user_id, course_name, title, scope, parse_status)
                VALUES (?, ?, '计算机网络', '私人资料题集', 'mine', 'parsed')
                """, setId, ownerId);
        jdbc.update("""
                INSERT INTO resource_material (material_id, set_id, course_name, title, material_type, source_type, parse_status)
                VALUES (?, ?, '计算机网络', '私人资料', 'pdf', 'agent', 'parsed')
                """, materialId, setId);
        jdbc.update("""
                INSERT INTO question_image (image_id, material_id, image_url)
                VALUES (?, ?, CONCAT('/question-platform/question-images/', ?, '.png'))
                """, imageId, materialId, imageId);
        writeImage(imageId);

        mvc.perform(get("/question-platform/question-images/" + imageId)).andExpect(status().isUnauthorized());
        mvc.perform(get("/question-platform/question-images/" + imageId).header("Token", otherToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/question-platform/question-images/" + imageId).header("Token", ownerToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"));
    }

    private void writeImage(String imageId) throws Exception {
        Path root = Path.of("target/test-uploads/d2-images/materials/question-images");
        Files.createDirectories(root);
        Files.write(root.resolve(imageId + ".png"), PNG);
    }

    private static String randomAlphanumeric(int length) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        StringBuilder value = new StringBuilder();
        java.util.Random random = new java.util.Random();
        for (int index = 0; index < length; index++) {
            value.append(alphabet.charAt(random.nextInt(alphabet.length())));
        }
        return value.toString();
    }
}
