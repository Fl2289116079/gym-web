package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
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

    /** 登录前自行种入分馆长账号（@BeforeEach 已清空业务表） */
    private String loginAsAdmin() {
        SysUser u = new SysUser();
        u.setUsername(ADMIN_PHONE);
        u.setPassword(BCrypt.hashpw(ADMIN_PWD, BCrypt.gensalt()));
        u.setRealName("分馆长");
        u.setRole(RoleConst.BRANCH_ADMIN);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);

        Map<String, Object> data = loginData(ADMIN_PHONE, ADMIN_PWD);
        assertEquals(RoleConst.BRANCH_ADMIN, data.get("role"));
        return (String) data.get("token");
    }

    /** 登录并返回响应 data（同时断言登录成功） */
    @SuppressWarnings("unchecked")
    private Map<String, Object> loginData(String username, String password) {
        Map<String, Object> body = Map.of("username", username, "password", password);
        ResponseEntity<Map> resp = rest.postForEntity("/api/v1/auth/login", body, Map.class);
        assertEquals(0, resp.getBody().get("code"), "登录应成功：" + resp.getBody());
        return (Map<String, Object>) resp.getBody().get("data");
    }

    /** 带 token 调接口，返回统一响应体 */
    private Map<String, Object> call(String token, HttpMethod method, String url, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("satoken", token);
        return rest.exchange(url, method, new HttpEntity<>(body, headers), Map.class).getBody();
    }

    /**
     * 不强制改密（PRD 3.3 规则 2 / 4.1 规则 4）：新建账号的初始密码、管理员重置后的新密码都可直接登录使用，
     * 登录响应不再携带强制改密标记。
     */
    @Test
    void passwordWorksDirectlyAfterCreateAndReset() {
        String adminToken = loginAsAdmin();
        String coachPhone = "13700002222";

        // 表单里指定了初始密码：按指定的下发（此前后端不接收该字段，提示的密码登不上，QA D-7）
        String customPhone = "13700003333";
        @SuppressWarnings("unchecked")
        Map<String, Object> custom = (Map<String, Object>) call(adminToken, HttpMethod.POST,
                "/api/v1/coaches", Map.of("name", "李教练", "phone", customPhone, "initialPassword", "coachPwd1"))
                .get("data");
        assertEquals("coachPwd1", custom.get("initialPassword"), "指定初始密码时应按指定的下发");
        assertEquals(RoleConst.COACH, loginData(customPhone, "coachPwd1").get("role"));
        assertEquals(400, call(adminToken, HttpMethod.POST, "/api/v1/coaches",
                Map.of("name", "王教练", "phone", "13700004444", "initialPassword", "123")).get("code"),
                "教练账号的初始密码仍须 ≥6 位");

        // 新建教练：未指定密码，初始密码取统一默认值 123456，仅在创建响应里返回一次
        @SuppressWarnings("unchecked")
        Map<String, Object> created = (Map<String, Object>) call(adminToken, HttpMethod.POST,
                "/api/v1/coaches", Map.of("name", "张教练", "phone", coachPhone)).get("data");
        String initialPwd = (String) created.get("initialPassword");
        assertEquals("123456", initialPwd, "未指定密码时初始密码应为默认值 123456");

        Map<String, Object> firstLogin = loginData(coachPhone, initialPwd);
        assertEquals(RoleConst.COACH, firstLogin.get("role"));
        assertFalse(firstLogin.containsKey("mustChangePwd"), "登录响应不应再带强制改密标记");
        assertEquals(0, call((String) firstLogin.get("token"), HttpMethod.GET,
                "/api/v1/students?pageNum=1&pageSize=10", null).get("code"), "新账号无需改密即可访问业务接口");

        // 管理员重置密码：新密码直接可用，旧密码失效
        SysUser coach = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, coachPhone));
        assertEquals(0, call(adminToken, HttpMethod.POST,
                "/api/v1/admin/users/" + coach.getId() + "/reset-password",
                Map.of("targetUserId", coach.getId(), "newPassword", "reset-pwd-6")).get("code"), "重置密码应成功");
        assertFalse(loginData(coachPhone, "reset-pwd-6").containsKey("mustChangePwd"), "重置后登录不应带强制改密标记");
        @SuppressWarnings("unchecked")
        Map<String, Object> stale = rest.postForEntity("/api/v1/auth/login",
                Map.of("username", coachPhone, "password", initialPwd), Map.class).getBody();
        assertEquals(400, stale.get("code"), "重置后旧密码应失效");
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

    /** 工作台汇总（FR-02）：登录后可访问，趋势为近 90 天 90 个点（前端按 30/60/90 天截取，v1.4.0），清库后指标为 0 */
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
        // v1.4.0：管理侧消课趋势补上 30/60/90 天切换，接口一次返回 90 天
        assertEquals(90, ((List<?>) data.get("trend")).size(), "趋势应为 90 个点");
        // Long 全局序列化为字符串（JacksonConfig），与既有契约一致
        assertEquals("0", data.get("todayConsumption"), "清库后今日消课为 0");
        assertEquals("0", data.get("totalStudents"), "清库后在册学员为 0");
        assertEquals(0, data.get("monthRenewalAmount"), "清库后本月续费金额为 0");
        assertEquals(0, ((List<?>) data.get("alertList")).size(), "清库后预警名单为空");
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
