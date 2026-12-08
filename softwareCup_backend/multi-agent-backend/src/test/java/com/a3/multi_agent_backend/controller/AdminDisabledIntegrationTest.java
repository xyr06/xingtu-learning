package com.a3.multi_agent_backend.controller;

import com.a3.multi_agent_backend.utils.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 管理功能关闭时的默认验收态：所有管理控制器（含课程初始化）都不注册，任一路径 404，
 * 登录用户也不能借管理入口触发维护操作。
 */
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./src/test/resources/d1-materials-test.env[.properties]",
        "app.upload-dir=target/test-uploads/d2-permissions",
        "app.admin.enabled=false",
        "model.deepseek.api-key="
})
@AutoConfigureMockMvc
class AdminDisabledIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;

    @Test
    void allAdminRoutesAreUnavailableWhenManagementIsDisabled() throws Exception {
        String token = jwt.genToken(Map.of("id", "NORMAL-" + java.util.UUID.randomUUID().toString().substring(0, 8)));

        // 课程初始化（此前没有管理开关的缺口）
        mvc.perform(get("/admin/course/init/status").param("courseName", "计算机网络").header("Token", token))
                .andExpect(status().isNotFound());
        mvc.perform(post("/admin/course/init").header("Token", token).contentType("application/json")
                        .content("{\"courseName\":\"计算机网络\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/admin/course/init/import").header("Token", token).contentType("application/json")
                        .content("{}"))
                .andExpect(status().isNotFound());
        // 匿名访问同样不可用（不注册 → 404，而不是 401/403 暴露存在性）
        mvc.perform(get("/admin/course/init/status").param("courseName", "计算机网络"))
                .andExpect(status().isNotFound());
        // 既有三个管理控制器仍保持关闭态
        mvc.perform(get("/admin/question-platform/questions").header("Token", token)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/articles").header("Token", token)).andExpect(status().isNotFound());
        mvc.perform(get("/admin/learning-resources").header("Token", token)).andExpect(status().isNotFound());
        // 普通用户功能不受影响
        mvc.perform(get("/health")).andExpect(jsonPath("$.code").value(200));
    }
}
