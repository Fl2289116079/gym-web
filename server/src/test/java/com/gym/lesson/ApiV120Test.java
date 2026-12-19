package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.SysUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v1.2.0 接口层回归（H2 + 随机端口，账号在用例内自行种入）：
 * 操作日志仅超管、阈值全员可读、学员姓名登录、逐人消课数、教练工作台提醒、报表接口可用、积分与排课接口。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ApiV120Test extends ServiceTestBase {

    private static final AtomicInteger USER_SEQ = new AtomicInteger();

    @Autowired
    private TestRestTemplate rest;

    /** 种入一个可登录账号，返回账号 ID */
    private Long seed(String role, String password, Long coachId, Long studentId) {
        SysUser u = new SysUser();
        u.setUsername("u" + USER_SEQ.incrementAndGet() + "-" + role.toLowerCase());
        u.setPassword(BCrypt.hashpw(password, BCrypt.gensalt()));
        u.setRealName("接口" + role);
        u.setRole(role);
        u.setBranchId(1L);
        u.setCoachId(coachId);
        u.setStudentId(studentId);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
        return u.getId();
    }

    @SuppressWarnings("unchecked")
    private String login(String username, String password) {
        Map<String, Object> body = Map.of("username", username, "password", password);
        Map<String, Object> resp = rest.postForEntity("/api/v1/auth/login", body, Map.class).getBody();
        assertEquals(0, resp.get("code"), "登录应成功：" + resp);
        return (String) ((Map<String, Object>) resp.get("data")).get("token");
    }

    private String tokenOf(String role) {
        Long coachId = role.equals(RoleConst.COACH) ? insertCoach("接口教练" + USER_SEQ.incrementAndGet()).getId() : null;
        SysUser u = userMapper.selectById(seed(role, "pw-123456", coachId, null));
        return login(u.getUsername(), "pw-123456");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> call(String token, HttpMethod method, String url, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("satoken", token);
        return rest.exchange(url, method, new HttpEntity<>(body, headers), Map.class).getBody();
    }

    private Map<String, Object> newStudentBody(String name) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("parentPhone", "13811112222");
        m.put("project", "跆拳道");
        m.put("lessonCount", 10);
        m.put("unlimited", false);
        m.put("expireDate", LocalDate.now().plusMonths(3).toString());
        m.put("lessonType", "1小时/次");
        m.put("registrationPrice", 2000);
        m.put("coachId", insertCoach("学员教练" + USER_SEQ.incrementAndGet()).getId());
        m.put("remark", "");
        return m;
    }

    @Test
    void logsOnlyForSuperAdminWhileConfigsReadableByAll() {
        String superToken = tokenOf(RoleConst.SUPER_ADMIN);
        String adminToken = tokenOf(RoleConst.BRANCH_ADMIN);
        String coachToken = tokenOf(RoleConst.COACH);

        assertEquals(403, call(adminToken, HttpMethod.GET, "/api/v1/logs", null).get("code"), "分馆长不再可查操作日志");
        assertEquals(0, call(superToken, HttpMethod.GET, "/api/v1/logs", null).get("code"));

        // 阈值改动要同步到每个子账号：教练也能读，但不能改
        Map<String, Object> configs = call(coachToken, HttpMethod.GET, "/api/v1/configs", null);
        assertEquals(0, configs.get("code"));
        assertEquals(3, ((Map<String, Object>) configs.get("data")).get("lowLessonThreshold"));
        assertEquals(403, call(coachToken, HttpMethod.PUT, "/api/v1/configs",
                Map.of("lowLessonThreshold", 5, "nearExpireDays", 7)).get("code"));
    }

    @Test
    void studentLogsInWithNameAndDefaultPassword() {
        String adminToken = tokenOf(RoleConst.BRANCH_ADMIN);

        Map<String, Object> created = call(adminToken, HttpMethod.POST, "/api/v1/students", newStudentBody("姓名登录学员"));
        assertEquals(0, created.get("code"), "新增学员应成功：" + created);

        String studentToken = login("姓名登录学员", SysUserService.STUDENT_DEFAULT_PASSWORD);
        Map<String, Object> profile = call(studentToken, HttpMethod.GET, "/api/v1/me/profile", null);
        assertEquals(0, profile.get("code"));
        assertEquals("姓名登录学员", ((Map<String, Object>) profile.get("data")).get("name"));
        assertEquals(false, ((Map<String, Object>) profile.get("data")).get("unlimited"));

        // 密码错误的提示不再写「手机号」
        @SuppressWarnings("unchecked")
        Map<String, Object> wrong = rest.postForEntity("/api/v1/auth/login",
                Map.of("username", "姓名登录学员", "password", "wrong-pwd"), Map.class).getBody();
        assertEquals(400, wrong.get("code"));
        assertTrue(String.valueOf(wrong.get("msg")).contains("账号或密码错误"));
    }

    @Test
    void batchConsumeAcceptsPerStudentCounts() {
        String adminToken = tokenOf(RoleConst.BRANCH_ADMIN);
        Long studentId = Long.valueOf(String.valueOf(call(adminToken, HttpMethod.POST,
                "/api/v1/students", newStudentBody("逐人消课数学员")).get("data")));

        Map<String, Object> precheck = call(adminToken, HttpMethod.POST, "/api/v1/consumptions/precheck",
                Map.of("studentIds", List.of(studentId)));
        assertEquals(0, precheck.get("code"));
        assertEquals(false, ((Map<String, Object>) ((List<?>) precheck.get("data")).get(0)).get("unlimited"));

        Map<String, Object> consumed = call(adminToken, HttpMethod.POST, "/api/v1/consumptions/batch",
                Map.of("items", List.of(Map.of("studentId", studentId, "count", 2))));
        assertEquals(0, consumed.get("code"), "逐人指定消课数应成功：" + consumed);
        Map<String, Object> row = (Map<String, Object>) ((List<?>) consumed.get("data")).get(0);
        assertEquals(2, row.get("count"));
        assertEquals(10.0, row.get("before"));
        assertEquals(8.0, row.get("after"));

        // 数量越界由 Bean Validation 拦截
        assertEquals(400, call(adminToken, HttpMethod.POST, "/api/v1/consumptions/batch",
                Map.of("items", List.of(Map.of("studentId", studentId, "count", 0)))).get("code"));
        assertEquals("1", call(adminToken, HttpMethod.GET, "/api/v1/consumptions/today", null).get("data"),
                "一次消 2 节只算 1 人次");
    }

    @Test
    void coachDashboardCarriesScheduleAndNinetyDayTrend() {
        Coach me = insertCoach("工作台教练");
        Student s = insertStudent("工作台学员", 10, me.getId());
        String coachToken = login(userMapper.selectById(seed(RoleConst.COACH, "pw-123456", me.getId(), null)).getUsername(), "pw-123456");

        // v1.5.0 起排课是每周循环的班级：教练给自己排一个明天那天的班
        Map<String, Object> created = call(coachToken, HttpMethod.POST, "/api/v1/schedule", Map.of(
                "weekday", LocalDate.now().plusDays(1).getDayOfWeek().getValue(), "startTime", "18:00", "endTime", "19:30",
                "project", "跆拳道", "studentIds", List.of(s.getId())));
        assertEquals(0, created.get("code"), "教练给自己排课应成功：" + created);

        Map<String, Object> dash = call(coachToken, HttpMethod.GET, "/api/v1/dashboard/summary", null);
        assertEquals(0, dash.get("code"));
        Map<String, Object> data = (Map<String, Object>) dash.get("data");
        assertEquals(90, ((List<?>) data.get("trend")).size(), "教练趋势为近三个月");
        assertTrue(((List<?>) data.get("todaySchedule")).isEmpty());
        List<?> tomorrow = (List<?>) data.get("tomorrowSchedule");
        assertEquals(1, tomorrow.size());
        assertEquals("跆拳道", ((Map<String, Object>) tomorrow.get(0)).get("project"));
        assertEquals("18:00", ((Map<String, Object>) tomorrow.get(0)).get("startTime"));
        assertEquals(LocalDate.now().plusDays(1).getDayOfWeek().getValue(),
                ((Map<String, Object>) tomorrow.get(0)).get("weekday"), "v1.5.0：带上周几");
        assertEquals(1, ((Map<String, Object>) tomorrow.get(0)).get("studentCount"));
        assertFalse(data.containsKey("renewalTrend"), "教练不可见续费金额趋势");

        // 教练打开「我的学员」「消课记录」用到的列表接口不再依赖 /coaches（那个接口对教练是 403）
        assertEquals(0, call(coachToken, HttpMethod.GET, "/api/v1/students?pageNum=1&pageSize=20", null).get("code"));
        assertEquals(0, call(coachToken, HttpMethod.GET,
                "/api/v1/consumptions?studentName=工作台&pageNum=1&pageSize=20", null).get("code"));

        // 管理侧工作台带续费金额趋势（近 90 天）
        String adminToken = tokenOf(RoleConst.BRANCH_ADMIN);
        Map<String, Object> adminDash = (Map<String, Object>) call(adminToken, HttpMethod.GET,
                "/api/v1/dashboard/summary", null).get("data");
        assertEquals(90, ((List<?>) adminDash.get("renewalTrend")).size());
        // v1.4.0：管理侧消课趋势也支持 30/60/90 天切换，接口统一返回 90 天（此前只有 30 天）
        assertEquals(90, ((List<?>) adminDash.get("trend")).size());
    }

    @Test
    void reportsAnswerManagerAndRejectCoach() {
        String adminToken = tokenOf(RoleConst.BRANCH_ADMIN);
        String coachToken = tokenOf(RoleConst.COACH);
        String range = "?start=" + LocalDate.now().minusMonths(1) + "&end=" + LocalDate.now();

        assertEquals(0, call(adminToken, HttpMethod.GET, "/api/v1/reports/consumption" + range, null).get("code"),
                "「查询当前区间」不再提示系统异常");
        assertEquals(0, call(adminToken, HttpMethod.GET, "/api/v1/reports/renewal" + range, null).get("code"));
        assertEquals(0, call(adminToken, HttpMethod.GET, "/api/v1/reports/active" + range, null).get("code"));
        assertEquals(403, call(coachToken, HttpMethod.GET, "/api/v1/reports/consumption" + range, null).get("code"));
    }

    @Test
    void pointsAndScheduleEndpointsWork() {
        String adminToken = tokenOf(RoleConst.BRANCH_ADMIN);
        Long studentId = Long.valueOf(String.valueOf(call(adminToken, HttpMethod.POST,
                "/api/v1/students", newStudentBody("积分接口学员")).get("data")));

        assertEquals(0, call(adminToken, HttpMethod.POST, "/api/v1/students/" + studentId + "/points/add",
                Map.of("points", 30)).get("code"));
        assertEquals(0, call(adminToken, HttpMethod.POST, "/api/v1/students/" + studentId + "/points/deduct",
                Map.of("points", 10, "remark", "兑换")).get("code"));
        Map<String, Object> tooMuch = call(adminToken, HttpMethod.POST, "/api/v1/students/" + studentId + "/points/deduct",
                Map.of("points", 100));
        assertEquals(400, tooMuch.get("code"), "余额不足应拒绝");
        assertTrue(String.valueOf(tooMuch.get("msg")).contains("余额不足"));

        Map<String, Object> page = call(adminToken, HttpMethod.GET, "/api/v1/points/students?keyword=积分接口", null);
        assertEquals(0, page.get("code"));
        assertEquals("1", ((Map<String, Object>) page.get("data")).get("total"));
        assertEquals(20, ((Map<String, Object>) ((List<?>) ((Map<String, Object>) page.get("data")).get("list")).get(0)).get("pointCount"));
    }

    @Test
    void branchAdminPasswordIsHonouredAndStudentResetUses123() {
        String superToken = tokenOf(RoleConst.SUPER_ADMIN);
        String adminToken = tokenOf(RoleConst.BRANCH_ADMIN);

        Map<String, Object> created = call(superToken, HttpMethod.POST, "/api/v1/admin/users",
                Map.of("username", "13900009999", "realName", "新建分馆长", "password", "abc12345"));
        assertEquals(0, created.get("code"), "超管建分馆长应成功：" + created);
        assertEquals("abc12345", ((Map<String, Object>) created.get("data")).get("initialPassword"),
                "表单里填的密码应生效（原缺陷 D-6）");
        assertEquals(403, call(adminToken, HttpMethod.POST, "/api/v1/admin/users",
                Map.of("username", "13900009998", "realName", "越权建号")).get("code"), "分馆长不能建分馆长");

        // 学员账号可重置为统一密码 123；教练账号仍须 ≥6 位
        Map<String, Object> student = call(adminToken, HttpMethod.POST, "/api/v1/students", newStudentBody("重置密码学员"));
        Long studentAccountId = userMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.STUDENT).eq(SysUser::getUsername, "重置密码学员")).getId();
        assertEquals(0, call(adminToken, HttpMethod.POST, "/api/v1/admin/users/" + studentAccountId + "/reset-password",
                Map.of("newPassword", "123")).get("code"));
        Long coachId = seed(RoleConst.COACH, "pw-123456", insertCoach("重置教练").getId(), null);
        assertEquals(400, call(adminToken, HttpMethod.POST, "/api/v1/admin/users/" + coachId + "/reset-password",
                Map.of("newPassword", "123")).get("code"));
    }
}
