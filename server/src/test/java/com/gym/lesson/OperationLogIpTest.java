package com.gym.lesson;

import com.gym.lesson.entity.SysUser;
import com.gym.lesson.service.OperationLogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 操作日志 IP 取值（PRD 4.12 / operation_log.ip）：
 * 线上请求经 Nginx 反代到本机 8080，要记客户端真实 IP 而不是反代的 127.0.0.1，且不能被客户端伪造的头带偏。
 */
class OperationLogIpTest extends ServiceTestBase {

    @Autowired
    private OperationLogService logService;

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** 以给定请求为当前请求上下文记一条日志，返回落库的 ip */
    private String recordedIp(MockHttpServletRequest request) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SysUser u = new SysUser();
        u.setId(1L);
        u.setRealName("测试");
        logService.recordLoginUser(u, "LOGIN", "测试", "");
        return logMapper.selectList(null).get(0).getIp();
    }

    @Test
    void takesRealIpHeaderWrittenByNginx() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Real-IP", " 1.2.3.4 ");
        // 客户端自带的 X-Forwarded-For 不能盖过 Nginx 写入的 X-Real-IP
        request.addHeader("X-Forwarded-For", "9.9.9.9");
        assertEquals("1.2.3.4", recordedIp(request));
    }

    @Test
    void takesLastForwardedHopWhichClientCannotForge() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        // 首跳是客户端自己填的，末跳才是代理追加的真实来源
        request.addHeader("X-Forwarded-For", "9.9.9.9, 5.6.7.8");
        assertEquals("5.6.7.8", recordedIp(request));
    }

    @Test
    void fallsBackToPeerAddressWithoutProxyHeaders() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.9");
        assertEquals("192.168.1.9", recordedIp(request));
    }

    @Test
    void stillWritesLogOutsideWebRequest() {
        // spring-test 在每个用例前会替当前线程绑定一个模拟请求，先解绑才能模拟非请求线程调用
        RequestContextHolder.resetRequestAttributes();
        SysUser u = new SysUser();
        u.setId(1L);
        u.setRealName("测试");
        logService.recordLoginUser(u, "LOGIN", "测试", "");
        assertEquals(1, logMapper.selectCount(null), "没有请求上下文也要落日志");
        assertEquals("", logMapper.selectList(null).get(0).getIp());
    }
}
