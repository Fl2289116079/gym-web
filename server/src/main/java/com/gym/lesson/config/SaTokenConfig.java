package com.gym.lesson.config;

import cn.dev33.satoken.interceptor.SaInterceptor;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Sa-Token 拦截：/api/v1/** 全部需要登录，白名单仅登录、健康检查与接口文档。
 * 登录拦截之后紧跟着分馆数据范围拦截（v1.5.0）：分馆长、教练、学员的查询按本馆过滤，超管不过滤。
 */
@Configuration
@RequiredArgsConstructor
public class SaTokenConfig implements WebMvcConfigurer {

    /** 登录接口：此时还没有「当前用户」，不能按分馆过滤账号 */
    private static final String LOGIN_PATH = "/api/v1/auth/login";

    private final BranchScopeInterceptor branchScopeInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new SaInterceptor(handle -> StpUtil.checkLogin()))
                .addPathPatterns("/api/**")
                .excludePathPatterns(
                        LOGIN_PATH,
                        "/api/v1/health",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html",
                        "/doc.html",
                        "/webjars/**"
                )
                .order(0);
        registry.addInterceptor(branchScopeInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns(LOGIN_PATH)
                .order(1);
    }
}
