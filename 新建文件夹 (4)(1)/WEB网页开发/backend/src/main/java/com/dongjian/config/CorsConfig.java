package com.dongjian.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 允许本地 Vite 开发服务器跨域访问 /api/**，并把流式响应头暴露给浏览器。
 * 生产构建后前端由 Spring Boot 同源提供，不依赖 CORS。
 */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:5173", "http://127.0.0.1:5173")
                .allowedMethods("GET", "POST", "OPTIONS", "PUT", "DELETE", "PATCH")
                .allowedHeaders("*")
                .exposedHeaders("x-dj-source", "x-dj-provider", "x-dj-model", "x-dj-fallback", "Retry-After")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
