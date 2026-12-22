package com.gym.lesson.config;

import cn.dev33.satoken.stp.StpUtil;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 按登录态设置分馆数据范围（v1.5.0）：分馆长、教练、学员只看本馆数据，超级管理员看全部。
 * 必须注册在 Sa-Token 的登录拦截之后（未登录请求先被拦下），且登录接口不在其拦截范围内——
 * 登录请求里还没有「当前用户」，此时如果带着上一个登录人的分馆去查账号，会查不到别的分馆的账号。
 */
@Component
@RequiredArgsConstructor
public class BranchScopeInterceptor implements HandlerInterceptor {

    private final Auth auth;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!StpUtil.isLogin()) {
            return true;
        }
        // 此时上下文尚未设置：会话缓存丢失时这里的回源查询不带分馆条件（按主键查，不涉及数据范围）
        LoginUser user = auth.current();
        if (!RoleConst.SUPER_ADMIN.equals(user.getRole()) && user.getBranchId() != null) {
            BranchScope.set(user.getBranchId());
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        // 线程会被下一个请求复用，必须清掉，否则下一个未登录的请求会沿用上一个请求的分馆
        BranchScope.clear();
    }
}
