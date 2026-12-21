package com.a3.multi_agent_backend.interceptors;

import com.a3.multi_agent_backend.utils.JwtUtil;
import com.a3.multi_agent_backend.utils.ThreadLocalUtil;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import java.util.Map;

@Component
public class LoginInterceptor implements AsyncHandlerInterceptor {

    private final JwtUtil jwtUtil;

    public LoginInterceptor(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        if (request.getDispatcherType() != DispatcherType.ASYNC) {
            response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-store");
        }
        String token = request.getHeader("Token");

        try {
            // 2. 验证并解析 JWT 令牌
            // 如果 token 是伪造的、或者已经过了有效期，JwtUtil.parseToken 会直接抛出异常
            Map<String, Object> map = jwtUtil.parseToken(token);

            // 3. 把用户信息放到 ThreadLocal 中
            ThreadLocalUtil.set(map);

            // 4. 验证通过，放行请求
            return true;
        } catch (Exception e) {
            // 解析失败（Token无效或为空），返回 401 未授权状态码并拦截
            response.setStatus(401);
            return false;
        }
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        ThreadLocalUtil.remove();
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        // 请求处理完毕，务必从 ThreadLocal 中移除用户信息，防止内存泄漏和数据串位
        ThreadLocalUtil.remove();
    }
}
