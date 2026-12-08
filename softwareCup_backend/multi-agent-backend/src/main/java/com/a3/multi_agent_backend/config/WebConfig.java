package com.a3.multi_agent_backend.config;

import com.a3.multi_agent_backend.interceptors.AdminAuthorizationInterceptor;
import com.a3.multi_agent_backend.interceptors.LoginInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Autowired
    private LoginInterceptor loginInterceptor;

    @Autowired
    private AdminAuthorizationInterceptor adminAuthorizationInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 管理端不再整体放行登录校验（D2）：管理请求统一由 AdminAuthorizationInterceptor 判定；
        // 关闭态保持既有 404 约定，因此管理前缀仍不参与登录拦截器的 401 短路。
        registry.addInterceptor(loginInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/user/login",
                        "/user/register",
                        "/user/avatar/*/image",
                        "/health",
                        "/ready",
                        // D9：部署自检（只暴露「主密钥是否就绪 / 是否需要恢复备份」，不含任何凭据）
                        "/agent/model/readiness",
                        "/demo/media/**",
                        "/user/health",
                        "/admin/**",
                        "/question-platform/question-images/**",
                        "/articles/*/image",
                        "/articles/assets/*/image",
                        "/library/resources/**",
                        "/public/images/**"
                );
        registry.addInterceptor(adminAuthorizationInterceptor)
                .addPathPatterns("/admin/**");
    }
}
