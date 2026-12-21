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
 * 管理功能启用时的服务端权限边界：匿名 401、登录但不在管理员白名单 403、白名单内可访问。
 * 白名单来自 app.admin.user-ids，未配置时默认对所有人拒绝。
 */
@SpringBootTest(properties = {
        "app.env-imports=optional:file:./src/test/resources/d1-materials-test.env[.properties]",
        "app.upload-dir=target/test-uploads/d2-permissions",
        "app.admin.enabled=true",
        "app.admin.user-ids=ADMIN-FIXED-ID-0001",
        "model.deepseek.api-key="
})
@AutoConfigureMockMvc
class AdminAuthorizationIntegrationTest {
    private static final String ADMIN_ID = "ADMIN-FIXED-ID-0001";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtUtil jwt;

    @Test
    void adminRoutesRequireLoginAndExplicitAdminAuthorization() throws Exception {
        String adminToken = jwt.genToken(Map.of("id", ADMIN_ID));
        String userToken = jwt.genToken(Map.of("id", "NORMAL-" + java.util.UUID.randomUUID().toString().substring(0, 8)));

        // 匿名：登录拦截器返回 401（空响应体）
        mvc.perform(get("/admin/course/init/status").param("courseName", "计算机网络"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/question-platform/questions")).andExpect(status().isUnauthorized());

        // 登录但非管理员：403
        mvc.perform(get("/admin/course/init/status").param("courseName", "计算机网络").header("Token", userToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/question-platform/questions").header("Token", userToken))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/articles").header("Token", userToken)).andExpect(status().isForbidden());
        mvc.perform(get("/admin/learning-resources").header("Token", userToken)).andExpect(status().isForbidden());

        // 伪造 Token：401
        mvc.perform(get("/admin/course/init/status").param("courseName", "计算机网络")
                        .header("Token", adminToken + "tamper")).andExpect(status().isUnauthorized());

        // 管理员：课程初始化状态查询可用（只读，不产生副作用）
        mvc.perform(get("/admin/course/init/status").param("courseName", "计算机网络").header("Token", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    void adminWriteEndpointsAlsoRequireTheWhitelist() throws Exception {
        String userToken = jwt.genToken(Map.of("id", "NORMAL-" + java.util.UUID.randomUUID().toString().substring(0, 8)));
        mvc.perform(post("/admin/course/init").header("Token", userToken).contentType("application/json")
                        .content("{\"courseName\":\"计算机网络\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/course/init/import").header("Token", userToken).contentType("application/json")
                        .content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/admin/articles/ART0000000000000000000001").header("Token", userToken))
                .andExpect(status().isForbidden());
    }
}
