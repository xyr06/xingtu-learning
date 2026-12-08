package com.a3.multi_agent_backend.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsConfig implements WebMvcConfigurer {
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")// 配置所有路径的跨域请求
                .allowedOriginPatterns("*")// 允许所有来源的请求
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")// 允许的HTTP方法
                .allowedHeaders("*") // 允许所有请求头
                .allowCredentials(true)// 允许携带凭证（如cookie）
                .maxAge(3600);// 最大缓存时间，单位秒
    }
}