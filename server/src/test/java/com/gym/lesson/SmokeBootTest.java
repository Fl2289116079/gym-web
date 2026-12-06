package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.RoleConst;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Web 启动冒烟（QA-CHECKLIST §1 S3–S5）：
 * - 健康检查免登录可用；
 * - 未登录访问业务接口统一 401 JSON 响应；
 * - 登录 → 带 token 访问业务接口全链路可用。
 * （H2 内存库环境；账号在用例内自行种入，不依赖数据初始化顺序。）
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SmokeBootTest extends ServiceTestBase {

    private static final String ADMIN_PHONE = "13900000000";
    private static final String ADMIN_PWD = "admin123";

    @Autowired
    private TestRestTemplate rest;

    /** 登录前自行种入分管长账号（@BeforeEach 已清空业务表） */
    private String loginAsAdmin() {
        SysUser u = new SysUser();
        u.setUsername(ADMIN_PHONE);
        u.setPassword(BCrypt.hashpw(ADMIN_PWD, BCrypt.gensalt()));
        u.setRealName("分管长");
        u.setRole(RoleConst.BRANCH_ADMIN);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setMustChangePwd(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);

        Map<String, Object> body = Map.of("username", ADMIN_PHONE, "password", ADMIN_PWD);
        @SuppressWarnings("unchecked")
        Map<String, Object> resp = rest.postForEntity("/api/v1/auth/login", body, Map.class).getBody();
        assertEquals(0, resp.get("code"), "登录应成功：" + resp);
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) resp.get("data");
        assertEquals(RoleConst.BRANCH_ADMIN, data.get("role"));
        assertEquals(Boolean.TRUE, data.get("mustChangePwd"));
        return (String) data.get("token");
    }

    @Test
    void healthIsPublic() {
        ResponseEntity<Map> resp = rest.getForEntity("/api/v1/health", Map.class);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertEquals(0, resp.getBody().get("code"));
        assertEquals("UP", resp.getBody().get("data"));
    }

    @Test
    void businessApiRequiresLogin() {
        ResponseEntity<Map> resp = rest.getForEntity(
                "/api/v1/students?pageNum=1&pageSize=10", Map.class);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertEquals(401, resp.getBody().get("code"), "未登录应返回统一 401 JSON");
    }

    @Test
    void loginThenBusinessApiWorks() {
        String token = loginAsAdmin();
        assertNotNull(token);

        HttpHeaders headers = new HttpHeaders();
        headers.add("satoken", token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);
        ResponseEntity<Map> students = rest.exchange(
                "/api/v1/students?pageNum=1&pageSize=10", HttpMethod.GET, entity, Map.class);
        assertEquals(0, students.getBody().get("code"), "带 token 的学员分页应成功");
        @SuppressWarnings("unchecked")
        Map<String, Object> page = (Map<String, Object>) students.getBody().get("data");
        assertEquals("0", page.get("total"), "清库后总数为 0");
    }

    /** 工作台汇总（FR-02）：登录后可访问，趋势为近 30 天 30 个点，清库后指标为 0 */
    @Test
    void dashboardSummaryWorks() {
        String token = loginAsAdmin();
        HttpHeaders headers = new HttpHeaders();
        headers.add("satoken", token);
        HttpEntity<Void> entity = new HttpEntity<>(headers);
        ResponseEntity<Map> resp = rest.exchange(
                "/api/v1/dashboard/summary", HttpMethod.GET, entity, Map.class);
        assertEquals(0, resp.getBody().get("code"), "工作台汇总应成功：" + resp.getBody());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) resp.getBody().get("data");
        assertEquals(30, ((List<?>) data.get("trend")).size(), "趋势应为 30 个点");
        // Long 全局序列化为字符串（JacksonConfig），与既有契约一致
        assertEquals("0", data.get("todayConsumption"), "清库后今日消课为 0");
        assertEquals("0", data.get("totalStudents"), "清库后在册学员为 0");
        assertEquals(0, data.get("monthRenewalAmount"), "清库后本月续费金额为 0");
        assertEquals(0, ((List<?>) data.get("expiringList")).size(), "清库后到期预警名单为空");
    }

    @Test
    void loginLockAfterFiveFailures() {
        // 连续 5 次密码错误后账号锁定（QA-CHECKLIST 1.2）
        SysUser u = new SysUser();
        u.setUsername("13700001111");
        u.setPassword(BCrypt.hashpw("right-pwd-6", BCrypt.gensalt()));
        u.setRealName("锁定测试账号");
        u.setRole(RoleConst.COACH);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setMustChangePwd(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);

        for (int i = 0; i < 5; i++) {
            Map<String, Object> wrong = Map.of("username", "13700001111", "password", "wrong-password");
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = rest.postForEntity(
                    "/api/v1/auth/login", wrong, Map.class).getBody();
            assertEquals(400, resp.get("code"));
        }
        // 第 6 次：正确密码也应被锁定拦截
        Map<String, Object> right = Map.of("username", "13700001111", "password", "right-pwd-6");
        @SuppressWarnings("unchecked")
        Map<String, Object> locked = rest.postForEntity(
                "/api/v1/auth/login", right, Map.class).getBody();
        assertEquals(400, locked.get("code"));
        assertEquals(true, String.valueOf(locked.get("msg")).contains("锁定"));
    }
}
