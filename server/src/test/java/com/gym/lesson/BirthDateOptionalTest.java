package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ExportService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 学员「出生年月」下线（PRD V1.2 / 4.3 注）：
 * 接口不再要求 birthDate（缺省可新增；编辑缺省时保留库内原值），导出不再含该列。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class BirthDateOptionalTest extends ServiceTestBase {

    private static final String ADMIN_PHONE = "13900000000";
    private static final String ADMIN_PWD = "admin123";

    @Autowired
    private TestRestTemplate rest;
    @Autowired
    private ExportService exportService;

    /** 种入分馆长并登录，返回带 token 的请求头（@BeforeEach 已清空账号表） */
    @SuppressWarnings("unchecked")
    private HttpHeaders adminHeaders() {
        SysUser u = new SysUser();
        u.setUsername(ADMIN_PHONE);
        u.setPassword(BCrypt.hashpw(ADMIN_PWD, BCrypt.gensalt()));
        u.setRealName("分馆长");
        u.setRole(RoleConst.BRANCH_ADMIN);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);

        Map<String, Object> body = Map.of("username", ADMIN_PHONE, "password", ADMIN_PWD);
        Map<String, Object> resp = rest.postForEntity("/api/v1/auth/login", body, Map.class).getBody();
        assertEquals(0, resp.get("code"), "登录应成功：" + resp);
        HttpHeaders headers = new HttpHeaders();
        headers.add("satoken", (String) ((Map<String, Object>) resp.get("data")).get("token"));
        return headers;
    }

    /** 新前端的新增/编辑表单入参（不含 birthDate；v1.2.0 起所属教练必填、不再录入登录手机号） */
    private Map<String, Object> formBody(String name) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", name);
        m.put("parentPhone", "13811112222");
        m.put("project", "跆拳道");
        m.put("lessonCount", 5);
        m.put("unlimited", false);
        m.put("expireDate", LocalDate.now().plusMonths(3).toString());
        m.put("lessonType", "1小时/次");
        m.put("registrationPrice", 2000);
        m.put("coachId", insertCoach("导出测试教练").getId());
        m.put("remark", "");
        return m;
    }

    @Test
    void createWithoutBirthDateSucceeds() {
        ResponseEntity<Map> resp = rest.postForEntity(
                "/api/v1/students", new HttpEntity<>(formBody("免出生年月学员"), adminHeaders()), Map.class);
        assertEquals(0, resp.getBody().get("code"), "不传 birthDate 应可新增：" + resp.getBody());

        Long id = Long.valueOf(String.valueOf(resp.getBody().get("data")));
        Student saved = studentMapper.selectById(id);
        assertNotNull(saved);
        assertEquals("免出生年月学员", saved.getName());
        assertNull(saved.getBirthDate(), "库内 birth_date 应为空");

        // v1.2.0：新增学员即自动开通学员端账号——账号=姓名、初始密码 123（PRD 3.3 规则 1）
        SysUser account = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.STUDENT).eq(SysUser::getStudentId, id));
        assertNotNull(account, "新增学员应自动开通账号");
        assertEquals("免出生年月学员", account.getUsername(), "学员账号应为姓名");
        assertTrue(BCrypt.checkpw("123", account.getPassword()), "学员账号初始密码应为 123");
    }

    @Test
    void updateWithoutBirthDateKeepsStoredValue() {
        // insertStudent 自带出生年月 2015-01-01，模拟存量数据
        Student s = insertStudent("存量学员", 8, null);
        ResponseEntity<Map> resp = rest.exchange("/api/v1/students/" + s.getId(), HttpMethod.PUT,
                new HttpEntity<>(formBody("存量学员改名"), adminHeaders()), Map.class);
        assertEquals(0, resp.getBody().get("code"), "不传 birthDate 应可编辑：" + resp.getBody());

        Student after = studentMapper.selectById(s.getId());
        assertEquals("存量学员改名", after.getName());
        assertEquals(s.getBirthDate(), after.getBirthDate(), "未传 birthDate 时保留库内原值，存量数据不丢");

        // 存量学员原本没有账号：编辑保存后补开，账号跟随新姓名
        SysUser account = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getRole, RoleConst.STUDENT).eq(SysUser::getStudentId, s.getId()));
        assertNotNull(account, "存量学员编辑后应补开账号");
        assertEquals("存量学员改名", account.getUsername());
    }

    @Test
    void exportOmitsBirthDateColumn() {
        insertStudent("导出学员", 8, null);
        ExportService.FileVO file = exportService.exportStudents("csv", new StudentQueryDTO(), manager());

        String csv = new String(file.bytes(), StandardCharsets.UTF_8).substring(1); // 去掉 UTF-8 BOM
        String[] lines = csv.split("\r\n");
        assertEquals(2, lines.length, "表头 + 1 行数据");
        List<String> header = List.of(lines[0].split(","));
        assertEquals(List.of("ID", "姓名", "家长联系方式"), header.subList(0, 3), "出生年月列已移除，其后列前移");
        assertEquals(header.size(), lines[1].split(",").length, "数据行须与表头逐列对齐");
        assertFalse(csv.contains("2015-01-01"), "出生年月的值不应出现在导出中");

        // 综合报表的学员名单 Sheet 复用同一处教练名映射：无人分配教练时也应能导出（曾因 Map.of().get(null) 抛 NPE）
        assertTrue(exportService.exportReport(manager()).bytes().length > 0, "综合报表应可导出");
    }
}
