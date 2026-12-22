package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.MonthlyBackupConfirmDTO;
import com.gym.lesson.dto.PointPresetDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.dto.RollbackDTO;
import com.gym.lesson.dto.SnapshotCreateDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.DashboardService;
import com.gym.lesson.service.ExportService;
import com.gym.lesson.service.MonthlyBackupService;
import com.gym.lesson.service.PointPresetService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.service.SystemVersionService;
import com.gym.lesson.vo.MonthRenewalOverviewVO;
import com.gym.lesson.vo.MonthlyBackupStatusVO;
import com.gym.lesson.vo.PointPresetVO;
import com.gym.lesson.vo.RenewResultVO;
import com.gym.lesson.vo.SnapshotOverviewVO;
import com.gym.lesson.vo.VersionLogVO;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v1.3.0 核心功能验证：
 * 1) 续费可自由切换限次 / 不限次；
 * 2) 工作台本月续费明细（折线图 + 当月续费学员）；
 * 3) 积分自定义快捷设置 CRUD 与权限边界；
 * 4) 月度学员数据本地备份状态 / Excel 生成 / 确认登记；
 * 5) 超管更新日志查看、3 版本存档保留上限、默认关闭回档开关拦截。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class V130FeaturesTest extends ServiceTestBase {

    @Autowired
    private StudentService studentService;
    @Autowired
    private DashboardService dashboardService;
    @Autowired
    private PointPresetService presetService;
    @Autowired
    private MonthlyBackupService backupService;
    @Autowired
    private SystemVersionService versionService;
    @Autowired
    private TestRestTemplate rest;

    @Test
    void renewCanSwitchBetweenLimitedAndUnlimited() {
        Coach coach = insertCoach("续费教练");
        Student limited = insertStudent("限次转不限次", 6, coach.getId());

        // 1) 限次 -> 不限次：课时清零，unlimited=1，到期日必填
        RenewDTO toUnlimitedMissingDate = new RenewDTO();
        toUnlimitedMissingDate.setPrice(new BigDecimal("1800"));
        toUnlimitedMissingDate.setUnlimited(true);
        assertThrows(BusinessException.class,
                () -> studentService.renew(manager(), limited.getId(), toUnlimitedMissingDate));

        LocalDate halfYear = LocalDate.now().plusMonths(6);
        RenewDTO toUnlimited = new RenewDTO();
        toUnlimited.setPrice(new BigDecimal("1800"));
        toUnlimited.setUnlimited(true);
        toUnlimited.setExpireDate(halfYear);
        toUnlimited.setRemark("换半年卡");
        RenewResultVO r1 = studentService.renew(manager(), limited.getId(), toUnlimited);
        assertEquals(Boolean.TRUE, r1.getUnlimited());
        assertLessons(6, r1.getBefore());
        assertLessons(0, r1.getAfter());
        assertLessons(0, r1.getLessonCount());

        Student after1 = studentMapper.selectById(limited.getId());
        assertTrue(after1.hasUnlimitedCard());
        assertLessons(0, after1.getLessonCount());
        assertEquals(halfYear, after1.getExpireDate());

        // 2) 不限次 -> 限次：课时必填，从 0 起算累加
        RenewDTO toLimitedMissingCount = new RenewDTO();
        toLimitedMissingCount.setPrice(new BigDecimal("1200"));
        toLimitedMissingCount.setUnlimited(false);
        assertThrows(BusinessException.class,
                () -> studentService.renew(manager(), limited.getId(), toLimitedMissingCount));

        LocalDate nextYear = LocalDate.now().plusMonths(12);
        RenewDTO toLimited = new RenewDTO();
        toLimited.setPrice(new BigDecimal("1200"));
        toLimited.setUnlimited(false);
        toLimited.setLessonCount(bd(20));
        toLimited.setExpireDate(nextYear);
        RenewResultVO r2 = studentService.renew(manager(), limited.getId(), toLimited);
        assertEquals(Boolean.FALSE, r2.getUnlimited());
        assertLessons(0, r2.getBefore());
        assertLessons(20, r2.getAfter());
        assertLessons(20, r2.getLessonCount());

        Student after2 = studentMapper.selectById(limited.getId());
        assertFalse(after2.hasUnlimitedCard());
        assertLessons(20, after2.getLessonCount());
        assertEquals(nextYear, after2.getExpireDate());

        List<RenewalRecord> records = renewalMapper.selectList(null);
        assertEquals(2, records.size());
        assertTrue(records.stream().anyMatch(r -> Integer.valueOf(1).equals(r.getUnlimited())));
        assertTrue(records.stream().anyMatch(r -> Integer.valueOf(0).equals(r.getUnlimited())));
    }

    @Test
    void monthRenewalsReturnsTrendAndCurrentMonthStudents() {
        Coach coach = insertCoach("张教练");
        Student s1 = insertStudent("续费学员甲", 5, coach.getId());
        Student s2 = insertUnlimitedStudent("续费学员乙", coach.getId());

        RenewDTO d1 = new RenewDTO();
        d1.setPrice(new BigDecimal("1000.00"));
        d1.setLessonCount(bd(10));
        d1.setUnlimited(false);
        d1.setExpireDate(LocalDate.now().plusMonths(3));
        studentService.renew(manager(), s1.getId(), d1);

        RenewDTO d2 = new RenewDTO();
        d2.setPrice(new BigDecimal("2500.50"));
        d2.setUnlimited(true);
        d2.setExpireDate(LocalDate.now().plusMonths(6));
        studentService.renew(manager(), s2.getId(), d2);

        // 教练无权查看本月续费明细
        BusinessException ex = assertThrows(BusinessException.class,
                () -> dashboardService.monthRenewals(coach(coach.getId()), null, null));
        assertEquals(403, ex.getCode());

        MonthRenewalOverviewVO overview = dashboardService.monthRenewals(manager(), null, null);
        assertEquals(0, new BigDecimal("3500.50").compareTo(overview.getTotalAmount()));
        assertEquals(2, overview.getRenewalCount());
        assertEquals(2, overview.getStudentCount());
        assertEquals(2, overview.getRecords().size());
        assertEquals(90, overview.getRenewalTrend().size());
        assertEquals(LocalDate.now().getDayOfMonth(), overview.getMonthDailyTrend().size());
        assertTrue(overview.getRecords().stream().anyMatch(r -> "续费学员乙".equals(r.getStudentName()) && r.isUnlimited()));
    }

    @Test
    void pointPresetsCrudAndRolePermissions() {
        PointPresetDTO add = new PointPresetDTO();
        add.setName("全勤奖励");
        add.setDelta(50);
        PointPresetVO created = presetService.create(manager(), add);
        assertNotNull(created.getId());
        assertEquals(50, created.getDelta());

        PointPresetDTO deduct = new PointPresetDTO();
        deduct.setName("迟到扣分");
        deduct.setDelta(-20);
        presetService.create(superAdmin(), deduct);

        // 校验 delta != 0
        PointPresetDTO zero = new PointPresetDTO();
        zero.setName("无效项");
        zero.setDelta(0);
        assertThrows(BusinessException.class, () -> presetService.create(manager(), zero));

        // 教练可读、不可增删改；学员不可读
        Coach c = insertCoach("积分教练");
        assertEquals(2, presetService.list(coach(c.getId())).size());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> presetService.create(coach(c.getId()), add)).getCode());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> presetService.delete(coach(c.getId()), created.getId())).getCode());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> presetService.list(studentUser(1L))).getCode());

        // 管理侧更新与删除
        PointPresetDTO edit = new PointPresetDTO();
        edit.setName("全勤超级奖");
        edit.setDelta(100);
        PointPresetVO updated = presetService.update(manager(), created.getId(), edit);
        assertEquals("全勤超级奖", updated.getName());
        assertEquals(100, updated.getDelta());

        presetService.delete(manager(), created.getId());
        assertEquals(1, presetService.list(manager()).size());
    }

    @Test
    void monthlyStudentBackupLifecycleAndEmptyExcelAllowed() throws Exception {
        // 0 名学员时也可查询状态与生成带表头的合法 Excel
        MonthlyBackupStatusVO before = backupService.status(manager());
        assertFalse(before.isBackedUpThisMonth());
        assertEquals(0, before.getStudentCount());
        ExportService.FileVO emptyFile = backupService.generateFile(manager());
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(emptyFile.bytes()))) {
            assertEquals("学员数据备份", wb.getSheetName(0));
            assertEquals("卡类型", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(0).getCell(4)));
            assertEquals("积分", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(0).getCell(6)));
        }

        // 添加学员后导出并手动确认
        Coach c = insertCoach("备份教练");
        insertStudent("备份学员A", 12, c.getId());
        ExportService.FileVO file = backupService.generateFile(manager());
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(file.bytes()))) {
            assertEquals("备份学员A", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(1).getCell(1)));
            assertEquals("课时卡", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(1).getCell(4)));
        }

        MonthlyBackupConfirmDTO confirm = new MonthlyBackupConfirmDTO();
        confirm.setFileName(file.filename());
        confirm.setFolderName("馆内建档");
        MonthlyBackupStatusVO after = backupService.confirm(manager(), confirm);
        assertTrue(after.isBackedUpThisMonth());
        assertEquals(1, after.getStudentCount());
        assertEquals("馆内建档", after.getLastFolderName());
        assertEquals(1, after.getRecentLogs().size());

        // 教练无权备份
        assertEquals(403, assertThrows(BusinessException.class,
                () -> backupService.status(coach(c.getId()))).getCode());
    }

    @Test
    void changelogSnapshotRetentionAndRollbackDisabledByDefault() {
        // 仅超管可查看更新日志与快照
        assertEquals(403, assertThrows(BusinessException.class, () -> versionService.changelog(manager())).getCode());
        assertEquals(403, assertThrows(BusinessException.class, () -> versionService.snapshotOverview(manager())).getCode());

        List<VersionLogVO> logs = versionService.changelog(superAdmin());
        assertTrue(logs.size() >= 4);
        // 更新日志的最新一条始终是代码里的当前版本（每次升版本只改常量与 releases.json，不必再改这里）
        assertEquals(SystemVersionService.CURRENT_VERSION, logs.get(0).getVersion());
        assertTrue(logs.get(0).isCurrent());

        // 连续创建 4 次存档，仅保留最近 3 个版本
        for (int i = 1; i <= 4; i++) {
            SnapshotCreateDTO dto = new SnapshotCreateDTO();
            dto.setTitle("存档-" + i);
            versionService.createManualSnapshot(superAdmin(), dto);
        }
        SnapshotOverviewVO overview = versionService.snapshotOverview(superAdmin());
        assertFalse(overview.isRollbackEnabled(), "默认配置下回档开关应关闭");
        assertEquals(3, overview.getSnapshots().size(), "最多保留 3 个版本的数据快照");
        assertEquals("存档-4", overview.getSnapshots().get(0).getTitle());
        assertEquals("存档-2", overview.getSnapshots().get(2).getTitle());

        // 默认关闭回档：即使提供了密码，也应被 403 拒绝
        SysUser realSuper = new SysUser();
        realSuper.setUsername("admin1");
        realSuper.setPassword(BCrypt.hashpw("super-pass-1", BCrypt.gensalt()));
        realSuper.setRealName("超管");
        realSuper.setRole(RoleConst.SUPER_ADMIN);
        realSuper.setBranchId(1L);
        realSuper.setStatus(1);
        realSuper.setLoginFailCnt(0);
        userMapper.insert(realSuper);
        LoginUser realSuperOp = superAdmin();
        realSuperOp.setId(realSuper.getId());
        realSuperOp.setUsername("admin1");

        RollbackDTO rb = new RollbackDTO();
        rb.setPassword("super-pass-1");
        Long targetId = overview.getSnapshots().get(0).getId();
        BusinessException denied = assertThrows(BusinessException.class,
                () -> versionService.rollback(realSuperOp, targetId, rb));
        assertEquals(403, denied.getCode());
    }

    @Test
    @SuppressWarnings("unchecked")
    void customSuperUsernameLoginWorksEndToEnd() {
        SysUser u = new SysUser();
        u.setUsername("admin1");
        u.setPassword(BCrypt.hashpw("test-pwd-123", BCrypt.gensalt()));
        u.setRealName("超级管理员");
        u.setRole(RoleConst.SUPER_ADMIN);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);

        Map<String, Object> loginResp = rest.postForEntity(
                "/api/v1/auth/login", Map.of("username", "admin1", "password", "test-pwd-123"), Map.class).getBody();
        assertEquals(0, loginResp.get("code"), "非手机号超管账号应能正常登录：" + loginResp);
        String token = (String) ((Map<String, Object>) loginResp.get("data")).get("token");

        HttpHeaders headers = new HttpHeaders();
        headers.add("satoken", token);
        ResponseEntity<Map> changelogResp = rest.exchange(
                "/api/v1/system/changelog", HttpMethod.GET, new HttpEntity<>(headers), Map.class);
        assertEquals(0, changelogResp.getBody().get("code"));
        assertTrue(((List<?>) changelogResp.getBody().get("data")).size() >= 4);
    }
}
