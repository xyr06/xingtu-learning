package com.a3.multi_agent_backend.interceptors;

import com.a3.multi_agent_backend.utils.JwtUtil;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 管理端服务端权限边界（D2）。
 *
 * <p>规则：
 * <ul>
 *   <li>管理功能关闭（app.admin.enabled=false）时管理控制器不注册，放行本拦截器后统一得到 404；</li>
 *   <li>启用时必须携带有效 Token，且用户 ID 在 app.admin.user-ids 白名单内；</li>
 *   <li>未配置白名单时默认“启用但对所有人拒绝”，避免误开放；</li>
 *   <li>管理路径不再整体放行登录校验，但为了保证「关闭态 = 404」的既有约定，
 *       本拦截器自行解析 Token（与登录拦截器使用同一 JwtUtil）。</li>
 * </ul>
 */
@Component
@Order(0)
public class AdminAuthorizationInterceptor implements AsyncHandlerInterceptor {
    private final List<String> adminUserIds;
    private final boolean adminEnabled;
    private final JwtUtil jwtUtil;

    public AdminAuthorizationInterceptor(@Value("${app.admin.enabled:false}") boolean adminEnabled,
                                         @Value("${app.admin.user-ids:}") String adminUserIds,
                                         JwtUtil jwtUtil) {
        this.adminEnabled = adminEnabled;
        this.jwtUtil = jwtUtil;
        this.adminUserIds = adminUserIds == null ? List.of()
                : Arrays.stream(adminUserIds.split(",")).map(String::strip).filter(value -> !value.isEmpty()).toList();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        if (!adminEnabled) {
            // 管理功能关闭：管理控制器不注册；这里放行以便统一得到 404（与默认验收态一致）。
            return true;
        }
        String userId = requesterId(request);
        if (userId == null) {
            response.setStatus(401);
            return false;
        }
        if (!adminUserIds.contains(userId)) {
            response.setStatus(403);
            return false;
        }
        return true;
    }

    private String requesterId(HttpServletRequest request) {
        Map<String, Object> claims = ThreadLocalUtil.get();
        if (claims != null && claims.get("id") != null) {
            return String.valueOf(claims.get("id"));
        }
        String token = request.getHeader("Token");
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            Object id = jwtUtil.parseToken(token).get("id");
            return id == null ? null : String.valueOf(id);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    /** 由 WebConfig 注册时使用；测试与文档据此核对白名单来源。 */
    public static String propertyName() {
        return "app.admin.user-ids";
    }
}
