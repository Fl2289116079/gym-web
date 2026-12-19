package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.alibaba.excel.EasyExcel;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.dto.StudentUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.GymBranch;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.StudentCoach;
import com.gym.lesson.entity.SysConfig;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.CoachService;
import com.gym.lesson.service.ConfigService;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.DashboardService;
import com.gym.lesson.service.ExportService;
import com.gym.lesson.service.PointService;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.service.StudentCoachService;
import com.gym.lesson.service.StudentImportService;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.service.SysUserService;
import com.gym.lesson.vo.AccountDeleteResultVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.CreatedAccountVO;
import com.gym.lesson.vo.DashboardVO;
import com.gym.lesson.vo.MeCourseVO;
import com.gym.lesson.vo.MonthRenewalOverviewVO;
import com.gym.lesson.vo.StudentImportResultVO;
import com.gym.lesson.vo.StudentVO;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v1.4.0 核心功能验证（V4.0 需求文档；用例来源即各项需求与 Bug 的验收要点）：
 * 1) 学员可同时归属多名教练：新增/编辑、指派累加、取消指派须保留至少一名、教练数据范围按归属集合；
 * 2) 超管删除账号：密码校验、释放学员（「未设置所属教练」计数）、取消后续排课、历史记录仍显示教练姓名；
 * 3) 每日上课积分可自定义；
 * 4) 消课记录检索：所属教练、仅预警学员；
 * 5) 消课记录导出（xlsx）、学员 Excel 导入与空白模板；
 * 6) 学员端课程内容；工作台预警名单覆盖三档、消课趋势 90 天、续费详情按教练/月份筛选。
 */
class V140FeaturesTest extends ServiceTestBase {

    @Autowired
    private StudentService studentService;
    @Autowired
    private StudentCoachService studentCoachService;
    @Autowired
    private SysUserService userService;
    @Autowired
    private CoachService coachService;
    @Autowired
    private ConsumptionService consumptionService;
    @Autowired
    private ConfigService configService;
    @Autowired
    private PointService pointService;
    @Autowired
    private DashboardService dashboardService;
    @Autowired
    private ScheduleService scheduleService;
    @Autowired
    private ExportService exportService;
    @Autowired
    private StudentImportService importService;
    @Autowired
    private com.gym.lesson.service.AuthService authService;
    @Autowired
    private com.gym.lesson.mapper.GymBranchMapper branchMapper;

    // ==================== 工具 ====================

    private StudentUpsertDTO newStudent(String name, Long... coachIds) {
        StudentUpsertDTO d = new StudentUpsertDTO();
        d.setName(name);
        d.setParentPhone("13800001234");
        d.setProject("跆拳道");
        d.setUnlimited(false);
        d.setLessonCount(bd(10));
        d.setRegistrationPrice(new BigDecimal("1000.00"));
        d.setExpireDate(LocalDate.now().plusMonths(6));
        d.setLessonType("1小时/次");
        d.setCoachIds(List.of(coachIds));
        return d;
    }

    /** 学员的归属教练 ID（按指派先后） */
    private List<Long> coachIdsOf(Long studentId) {
        return studentCoachService.listOfStudent(studentId).stream().map(StudentCoach::getCoachId).toList();
    }

    private List<String> names(List<StudentVO> vos) {
        return vos.stream().map(StudentVO::getName).toList();
    }

    private List<String> recordNames(List<ConsumptionVO> vos) {
        return vos.stream().map(ConsumptionVO::getStudentName).toList();
    }

    private LoginUser superOp() {
        SysUser u = new SysUser();
        u.setUsername("13900009999");
        u.setPassword(BCrypt.hashpw("super-pass", BCrypt.gensalt()));
        u.setRealName("测试超管");
        u.setRole(RoleConst.SUPER_ADMIN);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
        LoginUser op = new LoginUser();
        op.setId(u.getId());
        op.setRole(RoleConst.SUPER_ADMIN);
        op.setBranchId(1L);
        op.setRealName(u.getRealName());
        op.setUsername(u.getUsername());
        return op;
    }

    private SysUser insertAccount(String username, String realName, String role, Long coachId) {
        SysUser u = new SysUser();
        u.setUsername(username);
        u.setPassword(BCrypt.hashpw("123456", BCrypt.gensalt()));
        u.setRealName(realName);
        u.setRole(role);
        u.setCoachId(coachId);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
        return u;
    }

    private void consume(Long studentId) {
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(studentId));
        consumptionService.consumeBatch(dto, manager());
    }

    private ByteArrayInputStream xlsx(List<List<String>> rows) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        EasyExcel.write(bos).sheet("学员")
                .head(StudentImportService.HEADERS.stream().map(List::of).toList())
                .doWrite(rows);
        return new ByteArrayInputStream(bos.toByteArray());
    }

    // ==================== 1) 多教练 ====================

    @Test
    void studentCanBeAssignedToSeveralCoaches() {
        Coach a = insertCoach("甲教练");
        Coach b = insertCoach("乙教练");

        // 新增：同时归属两名教练，第一位是主教练；列表里两名教练的姓名都带出来
        Long id = studentService.create(manager(), newStudent("多教练学员", a.getId(), b.getId()));
        assertEquals(List.of(a.getId(), b.getId()), coachIdsOf(id));
        assertEquals(a.getId(), studentMapper.selectById(id).getCoachId());
        StudentVO vo = studentService.page(new StudentQueryDTO(), manager()).getList().get(0);
        assertEquals("甲教练、乙教练", vo.getCoachName());
        assertEquals(List.of(a.getId(), b.getId()), vo.getCoachIds());
        assertFalse(vo.getNoCoach());

        // 数据范围：两名教练各自都能查到、能访问这名学员
        assertTrue(names(studentService.page(new StudentQueryDTO(), coach(a.getId())).getList()).contains("多教练学员"));
        assertTrue(names(studentService.page(new StudentQueryDTO(), coach(b.getId())).getList()).contains("多教练学员"));
        assertNotNull(studentService.scopeChecked(id, coach(b.getId())));
        Coach other = insertCoach("丙教练");
        assertFalse(names(studentService.page(new StudentQueryDTO(), coach(other.getId())).getList()).contains("多教练学员"));
        assertThrows(BusinessException.class, () -> studentService.scopeChecked(id, coach(other.getId())));

        // 指派是累加：指派给丙后原有归属不变（此前是整列覆盖，等于把学员从甲乙名下抢走）
        assertEquals(1, studentService.assignCoach(manager(), List.of(id), other.getId()));
        assertEquals(List.of(a.getId(), b.getId(), other.getId()), coachIdsOf(id));
        assertEquals(0, studentService.assignCoach(manager(), List.of(id), other.getId()), "重复指派不产生重复归属");
        assertEquals(3, coachIdsOf(id).size());

        // 取消指派：移除的是主教练时，主教练落到剩余里最早指派的一位
        assertEquals(1, studentService.unassignCoach(manager(), List.of(id), a.getId()));
        assertEquals(List.of(b.getId(), other.getId()), coachIdsOf(id));
        assertEquals(b.getId(), studentMapper.selectById(id).getCoachId());

        // 编辑表单整组覆盖
        studentService.update(manager(), id, newStudent("多教练学员", other.getId()));
        assertEquals(List.of(other.getId()), coachIdsOf(id));
        assertEquals(other.getId(), studentMapper.selectById(id).getCoachId());

        // 只剩一名教练时不允许再取消：手工操作不能把学员的教练清空
        assertThrows(BusinessException.class,
                () -> studentService.unassignCoach(manager(), List.of(id), other.getId()));
        assertEquals(List.of(other.getId()), coachIdsOf(id));

        // 新增时一名教练都不给 → 拒绝（所属教练必填，PRD 4.3）
        assertThrows(BusinessException.class, () -> studentService.create(manager(), newStudent("无教练学员")));
        // 教练不能指派 / 取消指派
        assertThrows(BusinessException.class,
                () -> studentService.unassignCoach(coach(other.getId()), List.of(id), other.getId()));
        assertThrows(BusinessException.class,
                () -> studentService.assignCoach(coach(other.getId()), List.of(id), b.getId()));
        // 教练名下学员数：学员归属几名教练，就在几名教练名下各计一次
        assertEquals(1, coachService.list(manager(), null).stream()
                .filter(c -> c.getId().equals(other.getId())).findFirst().orElseThrow().getStudentCount());
        assertEquals(0, coachService.list(manager(), null).stream()
                .filter(c -> c.getId().equals(a.getId())).findFirst().orElseThrow().getStudentCount());
    }

    @Test
    void legacyStudentWithoutRelationRowsKeepsWorking() {
        // V7 回填之前的库 / 直插的数据：只有 student.coach_id，关系表没有记录
        Coach a = insertCoach("旧数据甲");
        Coach b = insertCoach("旧数据乙");
        Student s = insertStudent("旧数据学员", 10, a.getId());

        assertTrue(names(studentService.page(new StudentQueryDTO(), coach(a.getId())).getList()).contains("旧数据学员"));
        assertEquals("旧数据甲", studentService.page(new StudentQueryDTO(), manager()).getList().get(0).getCoachName());

        // 在旧数据上累加指派、再取消原教练，主教练正确落到新教练
        studentService.assignCoach(manager(), List.of(s.getId()), b.getId());
        assertEquals(List.of(a.getId(), b.getId()), coachIdsOf(s.getId()), "没有回填的关系按 coach_id 补认");
        studentService.unassignCoach(manager(), List.of(s.getId()), a.getId());
        assertEquals(b.getId(), studentMapper.selectById(s.getId()).getCoachId());
        assertTrue(names(studentService.page(new StudentQueryDTO(), coach(b.getId())).getList()).contains("旧数据学员"));
        assertFalse(names(studentService.page(new StudentQueryDTO(), coach(a.getId())).getList()).contains("旧数据学员"));
    }

    // ==================== 2) 超管删除账号 ====================

    @Test
    void superAdminDeletesCoachAndReleasesStudents() {
        LoginUser superUser = superOp();
        Coach leaving = insertCoach("离职教练");
        Coach staying = insertCoach("留任教练");
        SysUser coachAccount = insertAccount("13700009999", "离职教练", RoleConst.COACH, leaving.getId());
        Long onlyLeaving = studentService.create(manager(), newStudent("只跟离职教练", leaving.getId()));
        Long both = studentService.create(manager(), newStudent("两名教练都跟", leaving.getId(), staying.getId()));

        // 历史数据：一条消课记录、一节历史排课、一节明天的排课
        ConsumptionRecord r = insertRecord(onlyLeaving, 10, 9);
        consumptionMapper.update(null, new LambdaUpdateWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getId, r.getId()).set(ConsumptionRecord::getCoachId, leaving.getId()));
        // v1.5.0 起排课是每周循环的班级：这个教练有一节课在昨天、一节在明天，分别是两个班
        insertClass(leaving, LocalDate.now().minusDays(1), "18:00", "19:00", onlyLeaving);
        insertClass(leaving, LocalDate.now().plusDays(1), "18:00", "19:00", onlyLeaving, both);

        // 非超管不能删；密码错误不能删；两种情况下数据都不动
        assertThrows(BusinessException.class,
                () -> userService.deleteAccount(manager(), coachAccount.getId(), "super-pass"));
        assertThrows(BusinessException.class,
                () -> userService.deleteAccount(superUser, coachAccount.getId(), "wrong-pass"));
        assertThrows(BusinessException.class,
                () -> userService.deleteAccount(superUser, coachAccount.getId(), ""));
        assertEquals(0, userMapper.selectById(coachAccount.getId()).getIsDeleted());
        assertEquals(leaving.getId(), studentMapper.selectById(onlyLeaving).getCoachId());

        AccountDeleteResultVO vo = userService.deleteAccount(superUser, coachAccount.getId(), "super-pass");
        assertEquals(2, vo.getReleasedStudents());
        assertEquals(1, vo.getNoCoachStudents(), "只跟离职教练的那名学员变为未设置所属教练");
        assertEquals(2, vo.getCancelledSchedules(), "名下两个排课班级一并删除");

        // 账号与教练档案都是标记删除，不是物理删除
        SysUser deleted = userMapper.selectById(coachAccount.getId());
        assertEquals(1, deleted.getIsDeleted());
        assertEquals(0, deleted.getStatus());
        assertTrue(deleted.getUsername().endsWith("#deleted#" + coachAccount.getId()), "登录名腾出来给后续新建");
        assertEquals(1, coachMapper.selectById(leaving.getId()).getIsDeleted());
        assertNull(userService.getByUsername("13700009999"), "已删除账号不能再按登录名登录");

        // 名下学员全部释放；还有其他教练的学员主教练落到剩下的教练
        assertNull(studentMapper.selectById(onlyLeaving).getCoachId());
        assertEquals(staying.getId(), studentMapper.selectById(both).getCoachId());
        StudentVO released = studentService.page(new StudentQueryDTO(), manager()).getList().stream()
                .filter(v -> v.getId().equals(onlyLeaving)).findFirst().orElseThrow();
        assertTrue(released.getNoCoach(), "未设置所属教练（页面标蓝色）");
        assertNull(released.getCoachName());
        assertTrue(coachIdsOf(onlyLeaving).isEmpty());
        assertEquals(List.of(staying.getId()), coachIdsOf(both), "关系表里离职教练的归属被清掉，留任教练的保留");
        assertEquals(staying.getId(), studentMapper.selectById(both).getCoachId());

        // 列表里不再出现已删除的教练
        assertTrue(coachService.list(manager(), null).stream().noneMatch(c -> c.getId().equals(leaving.getId())));
        assertEquals(0, classMapper.selectCount(new LambdaQueryWrapper<com.gym.lesson.entity.ScheduleClass>()
                .eq(com.gym.lesson.entity.ScheduleClass::getCoachId, leaving.getId())), "班级随教练账号删除");

        // 历史消课记录保留，任课教练姓名仍取得到（这正是不做物理删除的原因）
        List<ConsumptionVO> records = consumptionService.listForExport(new RecordQueryDTO(), manager());
        assertEquals(1, records.size());
        assertEquals("离职教练", records.get(0).getCoachName());

        // 释放出来的学员可以重新指派：原先没有教练，指派后主教练就是这位
        studentService.assignCoach(manager(), List.of(onlyLeaving), staying.getId());
        assertEquals(staying.getId(), studentMapper.selectById(onlyLeaving).getCoachId());
        assertFalse(studentService.page(new StudentQueryDTO(), manager()).getList().stream()
                .filter(v -> v.getId().equals(onlyLeaving)).findFirst().orElseThrow().getNoCoach());

        // 登录名已腾出：同一手机号可以再建教练
        userService.createCoachAccount(manager(), "13700009999", "新教练", insertCoach("新教练").getId(), null, null);
        assertNotNull(userService.getByUsername("13700009999"));
        // 重复删除、删超管自己，都被拒绝
        assertThrows(BusinessException.class,
                () -> userService.deleteAccount(superUser, coachAccount.getId(), "super-pass"));
        assertThrows(BusinessException.class,
                () -> userService.deleteAccount(superUser, superUser.getId(), "super-pass"));
        assertEquals(0, userMapper.selectById(superUser.getId()).getIsDeleted());
    }

    @Test
    void deletingCoachFromCoachManagementNeedsSuperPassword() {
        LoginUser superUser = superOp();
        Coach a = insertCoach("管理页删除");
        SysUser account = insertAccount("13700009998", "管理页删除", RoleConst.COACH, a.getId());
        Long sid = studentService.create(manager(), newStudent("管理页学员", a.getId()));

        // 分馆长在教练管理里只能停用，不能删除；超管密码错误也不行
        assertThrows(BusinessException.class, () -> coachService.delete(manager(), a.getId(), "super-pass"));
        assertThrows(BusinessException.class, () -> coachService.delete(superUser, a.getId(), "wrong"));
        assertEquals(0, coachMapper.selectById(a.getId()).getIsDeleted());

        AccountDeleteResultVO vo = coachService.delete(superUser, a.getId(), "super-pass");
        assertEquals(1, vo.getReleasedStudents());
        assertEquals(1, vo.getNoCoachStudents());
        assertNull(studentMapper.selectById(sid).getCoachId());
        assertEquals(1, userMapper.selectById(account.getId()).getIsDeleted());
    }

    @Test
    void deletingStudentOrBranchAdminAccountOnlyRemovesLogin() {
        LoginUser superUser = superOp();
        Coach a = insertCoach("删账号教练");
        Long sid = studentService.create(manager(), newStudent("账号被删学员", a.getId()));
        SysUser account = userService.accountOfStudent(sid);
        assertNotNull(account);

        AccountDeleteResultVO vo = userService.deleteAccount(superUser, account.getId(), "super-pass");
        assertEquals(0, vo.getReleasedStudents());
        assertNull(userService.accountOfStudent(sid), "学员端登录已收回");
        assertNotNull(studentMapper.selectById(sid), "学员档案保留");
        assertEquals(a.getId(), studentMapper.selectById(sid).getCoachId());

        // 编辑档案不会把被删除的账号自动补开；列表里显示为「未开通」
        studentService.update(manager(), sid, newStudent("账号被删学员", a.getId()));
        assertNull(userService.accountOfStudent(sid));
        assertNull(studentService.page(new StudentQueryDTO(), manager()).getList().get(0).getAccountStatus());

        // 需要恢复时在学员列表手动「开通」：登录名仍是姓名（已删除的行不占名字）
        CreatedAccountVO reopened = userService.openStudentAccount(manager(), sid);
        assertEquals("账号被删学员", reopened.getUsername());

        // 分馆长账号可删；已删除的账号不能改状态、不能重置密码
        SysUser admin = insertAccount("13900009998", "待删分馆长", RoleConst.BRANCH_ADMIN, null);
        userService.deleteAccount(superUser, admin.getId(), "super-pass");
        assertEquals(1, userMapper.selectById(admin.getId()).getIsDeleted());
        assertThrows(BusinessException.class,
                () -> userService.updateAccount(superUser, admin.getId(), 1, null, null));
        assertThrows(BusinessException.class,
                () -> authService.resetPassword(admin.getId(), "123456", superUser));
    }

    // ==================== 3) 每日上课积分可配置 ====================

    @Test
    void dailyPointRewardIsConfigurable() {
        assertEquals(PointService.DAILY_REWARD, configService.dailyPointReward(), "默认 300");

        Student custom = insertStudent("自定义积分", 10, null);
        configService.update(manager(), SysConfig.KEY_DAILY_POINT_REWARD, "500");
        assertEquals(500, pointService.dailyRewardPreview(custom));
        consume(custom.getId());
        assertEquals(500, studentMapper.selectById(custom.getId()).getPointCount());
        assertEquals(500, pointService.pageLogs(custom.getId(), new PageParam(), manager()).getList().get(0).getDelta());

        // 配置为 0：不发积分，也不登记发放日
        configService.update(manager(), SysConfig.KEY_DAILY_POINT_REWARD, "0");
        Student zero = insertStudent("零积分", 10, null);
        consume(zero.getId());
        assertEquals(0, studentMapper.selectById(zero.getId()).getPointCount());
        assertNull(studentMapper.selectById(zero.getId()).getLastPointRewardDate());

        // 超出范围被拒绝；改回默认，避免影响其它用例
        assertThrows(BusinessException.class,
                () -> configService.update(manager(), SysConfig.KEY_DAILY_POINT_REWARD, String.valueOf(ConfigService.MAX_DAILY_POINT_REWARD + 1)));
        assertThrows(BusinessException.class,
                () -> configService.update(manager(), SysConfig.KEY_DAILY_POINT_REWARD, "abc"));
        configService.update(manager(), SysConfig.KEY_DAILY_POINT_REWARD, "300");
    }

    // ==================== 4) 消课记录检索 ====================

    @Test
    void recordSearchSupportsOwnerCoachAndAlertOnly() {
        Coach a = insertCoach("检索甲");
        Coach b = insertCoach("检索乙");
        Coach c = insertCoach("检索丙");
        Student normal = insertStudent("检索正常", 20, a.getId());
        Student low = insertStudent("检索课时少", 1, a.getId());
        StudentCoach rel = new StudentCoach();
        rel.setStudentId(low.getId());
        rel.setCoachId(b.getId());
        studentCoachMapper.insert(rel);
        insertRecord(normal.getId(), 20, 19);
        insertRecord(low.getId(), 1, 0);

        // 所属教练：学员归属该教练即命中（消课记录本身不是这名教练发起的）
        RecordQueryDTO byOwner = new RecordQueryDTO();
        byOwner.setOwnerCoachId(b.getId());
        assertEquals(List.of("检索课时少"), recordNames(consumptionService.listForExport(byOwner, manager())));
        byOwner.setOwnerCoachId(a.getId());
        assertEquals(2, consumptionService.listForExport(byOwner, manager()).size());

        // 仅预警学员：与学员列表「仅显示预警学员」同口径
        RecordQueryDTO alert = new RecordQueryDTO();
        alert.setAlertOnly(true);
        assertEquals(List.of("检索课时少"), recordNames(consumptionService.listForExport(alert, manager())));

        // 教练的数据范围仍然生效：丙教练的「仅预警」查不到别人的学员
        RecordQueryDTO alertScoped = new RecordQueryDTO();
        alertScoped.setAlertOnly(true);
        assertTrue(consumptionService.listForExport(alertScoped, coach(c.getId())).isEmpty());
        assertEquals(List.of("检索课时少"),
                recordNames(consumptionService.listForExport(alertScoped, coach(b.getId()))));
    }

    // ==================== 5) 导出 / 导入 ====================

    @Test
    void consumptionExportIsXlsxWithScheduleColumns() throws Exception {
        Coach a = insertCoach("导出教练");
        Student s = insertStudent("导出学员", 10, a.getId());
        insertRecord(s.getId(), 10, 9);
        // 直插的记录不会动学员余额：把余额同步成「消完这节课后」的 9，数据才自洽
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, s.getId()).set(Student::getLessonCount, 9));
        insertClass(a, LocalDate.now(), "10:00", "11:30", s.getId());

        RecordQueryDTO q = new RecordQueryDTO();
        q.setStudentId(s.getId());
        ExportService.FileVO file = exportService.exportConsumptions(q, manager());
        assertTrue(file.filename().startsWith("消课记录_导出学员_全部"), file.filename());

        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(file.bytes()))) {
            assertEquals(2, wb.getNumberOfSheets(), "数据 + 列说明");
            Sheet sheet = wb.getSheetAt(0);
            Row head = sheet.getRow(0);
            // 前 8 列按需求所列顺序
            assertEquals(List.of("姓名", "开课时间", "消课时间", "剩余课时", "到期时间", "总课时", "截止时间", "课程类型"),
                    List.of(head.getCell(0).getStringCellValue(), head.getCell(1).getStringCellValue(),
                            head.getCell(2).getStringCellValue(), head.getCell(3).getStringCellValue(),
                            head.getCell(4).getStringCellValue(), head.getCell(5).getStringCellValue(),
                            head.getCell(6).getStringCellValue(), head.getCell(7).getStringCellValue()));
            Row row = sheet.getRow(1);
            assertEquals("导出学员", row.getCell(0).getStringCellValue());
            assertTrue(row.getCell(1).getStringCellValue().endsWith("10:00"), "开课时间=当天排课开始");
            assertTrue(row.getCell(6).getStringCellValue().endsWith("11:30"), "截止时间=当天排课结束");
            assertEquals("9", row.getCell(3).getStringCellValue(), "剩余课时=这次消课之后的余额");
            assertEquals("10", row.getCell(5).getStringCellValue(), "总课时=已消 1 + 剩余 9");
            assertEquals("导出教练", row.getCell(11).getStringCellValue(), "所属教练");
        }

        // 当天没排课：开课/截止时间留空
        Student noSchedule = insertStudent("没排课学员", 5, a.getId());
        insertRecord(noSchedule.getId(), 5, 4);
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, noSchedule.getId()).set(Student::getLessonCount, 4));
        RecordQueryDTO q2 = new RecordQueryDTO();
        q2.setStudentId(noSchedule.getId());
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(exportService.exportConsumptions(q2, manager()).bytes()))) {
            Row row = wb.getSheetAt(0).getRow(1);
            assertEquals("", row.getCell(1).getStringCellValue());
            assertEquals("", row.getCell(6).getStringCellValue());
        }

        // 没有记录时给出业务提示；教练不能导出
        RecordQueryDTO empty = new RecordQueryDTO();
        empty.setStudentId(-1L);
        assertThrows(BusinessException.class, () -> exportService.exportConsumptions(empty, manager()));
        assertThrows(BusinessException.class, () -> exportService.exportConsumptions(q, coach(a.getId())));
    }

    @Test
    void importStudentsFromTemplateFile() throws Exception {
        // 预置一名本馆在册学员（带教练/项目/课时类型/到期），验证覆盖更新只动文件里填了的字段
        Coach keptCoach = insertCoach("在册教练");
        Student kept = insertStudent("在册学员", 9, keptCoach.getId());
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, kept.getId())
                .set(Student::getParentPhone, "13911111111")
                .set(Student::getExpireDate, LocalDate.of(2027, 1, 31))
                .set(Student::getRemark, "旧备注"));

        List<List<String>> rows = List.of(
                // 全字段的行：卡号/教练列/性别/生日/报名时间都给上（教练列暂不自动关联）
                List.of("导入一号", "13800000001", "6008561160", "胡教练", "男", "2016-06-13", "", "", "备注一", "2025-06-15 18:08"),
                // 只填必填的行
                List.of("导入二号", "13800000002", "", "", "", "", "", "", "", ""),
                // 覆盖更新的行：姓名+手机号与在册学员相同，只填到期与备注
                List.of("在册学员", "13911111111", "", "", "", "", "2027-12-31", "", "新备注", ""),
                // 性别不合法的行：整份文件不导入
                List.of("导入三号", "13800000003", "", "", "未知", "", "", "", "", ""));

        // 有一行错误：整份都不导入，错误按行号返回
        StudentImportResultVO failed = importService.importStudents(manager(), null, xlsx(rows));
        assertEquals(4, failed.getTotal());
        assertEquals(0, failed.getImported());
        assertEquals(1, failed.getErrors().size());
        assertEquals(5, failed.getErrors().get(0).getRow(), "Excel 行号（表头是第 1 行）");
        assertEquals("导入三号", failed.getErrors().get(0).getName());
        assertEquals(1, studentMapper.selectCount(null), "有错时一行都不导入");

        // 改正后重传：三行成功——两行新增、一行覆盖更新
        List<List<String>> okRows = List.of(rows.get(0), rows.get(1), rows.get(2));
        StudentImportResultVO ok = importService.importStudents(manager(), null, xlsx(okRows));
        assertEquals(2, ok.getImported());
        assertEquals(1, ok.getUpdated());
        assertEquals(1, ok.getUpdatedRows().size());
        assertTrue(ok.getErrors().isEmpty());
        assertEquals(3, studentMapper.selectCount(null), "重复行是覆盖更新，不产生新学员（1 预置 + 2 新增）");

        // 新增行：卡号/性别/生日入库、报名时间写入 createdAt、无教练、账号自动开通
        Student one = studentMapper.selectOne(new LambdaQueryWrapper<Student>().eq(Student::getName, "导入一号"));
        assertEquals("6008561160", one.getCardNo());
        assertEquals("男", one.getGender());
        assertEquals(LocalDate.of(2016, 6, 13), one.getBirthDate());
        assertNull(one.getExpireDate(), "到期时间没填就是未设置");
        assertLessons(0, one.getLessonCount(), "剩余课时没填按 0");
        assertNull(one.getProject(), "项目旧表里没有，留空待补");
        assertNull(one.getLessonType());
        assertEquals(0, one.getRegistrationPrice().compareTo(BigDecimal.ZERO));
        assertNull(one.getCoachId(), "教练列暂不自动关联");
        assertEquals(List.of(), coachIdsOf(one.getId()));
        assertEquals(LocalDateTime.of(2025, 6, 15, 18, 8), one.getCreatedAt(), "报名时间写入 createdAt");
        assertEquals("导入一号", userService.accountOfStudent(one.getId()).getUsername());
        assertEquals(Long.valueOf(1L), one.getBranchId(), "分馆长导入落到本馆");

        Student two = studentMapper.selectOne(new LambdaQueryWrapper<Student>().eq(Student::getName, "导入二号"));
        assertNull(two.getCardNo());
        assertNull(two.getGender());

        // 覆盖更新行：只更新文件里填了的字段（到期/备注），项目/课时/价格/教练/账号/报名时间都保留
        Student keptAfter = studentMapper.selectById(kept.getId());
        assertEquals(LocalDate.of(2027, 12, 31), keptAfter.getExpireDate(), "文件里填了的字段覆盖");
        assertEquals("新备注", keptAfter.getRemark());
        assertEquals("跆拳道", keptAfter.getProject(), "文件里空着的字段保留系统原值");
        assertEquals("1小时/次", keptAfter.getLessonType());
        assertLessons(9, keptAfter.getLessonCount());
        assertEquals(keptCoach.getId(), keptAfter.getCoachId());
        assertNull(userService.accountOfStudent(kept.getId()), "覆盖更新不额外开通账号");

        // 同一份再传一次：仍然只是覆盖，数量不变
        StudentImportResultVO again = importService.importStudents(manager(), null, xlsx(okRows));
        assertEquals(0, again.getImported());
        assertEquals(3, again.getUpdated());
        assertEquals(3, studentMapper.selectCount(null));

        // 文件内姓名+手机号重复按行报错
        StudentImportResultVO dup = importService.importStudents(manager(), null, xlsx(List.of(
                rows.get(0),
                List.of("导入一号", "13800000001", "", "", "", "", "", "", "", ""))));
        assertEquals(0, dup.getImported());
        assertEquals(1, dup.getErrors().size());
        assertTrue(dup.getErrors().get(0).getReason().contains("重复"));

        // 教练不能导入；分馆长不能导入到别的分馆；超管必须指定分馆
        Coach anyCoach = insertCoach("导入教练");
        assertThrows(BusinessException.class,
                () -> importService.importStudents(coach(anyCoach.getId()), null, xlsx(okRows)));
        GymBranch branch = new GymBranch();
        branch.setName("导入测试分馆");
        branch.setStatus(1);
        branchMapper.insert(branch);
        BusinessException cross = assertThrows(BusinessException.class,
                () -> importService.importStudents(manager(), branch.getId(), xlsx(okRows)));
        assertTrue(cross.getMessage().contains("本馆"), cross.getMessage());
        // superOp() 会插一条超管账号：只建一次，下面两处复用
        LoginUser superOp = superOp();
        BusinessException noBranch = assertThrows(BusinessException.class,
                () -> importService.importStudents(superOp, null, xlsx(okRows)));
        assertTrue(noBranch.getMessage().contains("请选择要导入的分馆"), noBranch.getMessage());

        // 超管指定分馆：新学员落到所选分馆
        StudentImportResultVO bySuper = importService.importStudents(superOp, branch.getId(),
                xlsx(List.of(List.of("超管导入学员", "13800000009", "", "", "", "", "", "", "", ""))));
        assertEquals(1, bySuper.getImported());
        assertEquals(branch.getId(), studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getName, "超管导入学员")).getBranchId());

        // 非模板文件、认不出表头、缺列的文件给出中文提示
        assertThrows(BusinessException.class,
                () -> importService.importStudents(manager(), null, new ByteArrayInputStream("not an excel file".getBytes())));
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        EasyExcel.write(bos).sheet("学员")
                .head(List.of(List.of("随便一"), List.of("随便二"), List.of("随便三"))).doWrite(List.of());
        BusinessException noHead = assertThrows(BusinessException.class,
                () -> importService.importStudents(manager(), null, new ByteArrayInputStream(bos.toByteArray())));
        assertTrue(noHead.getMessage().contains("没有找到表头"), noHead.getMessage());
        ByteArrayOutputStream missing = new ByteArrayOutputStream();
        EasyExcel.write(missing).sheet("学员")
                .head(List.of(List.of("学员姓名"), List.of("手机号码"), List.of("生日"))).doWrite(List.of());
        BusinessException bad = assertThrows(BusinessException.class,
                () -> importService.importStudents(manager(), null, new ByteArrayInputStream(missing.toByteArray())));
        assertTrue(bad.getMessage().contains("缺少列"), bad.getMessage());

        // 旧系统导出文件前面有标题行（第 1 行不是表头）：自动往后找表头
        ByteArrayOutputStream titled = new ByteArrayOutputStream();
        EasyExcel.write(titled).sheet("Sheet1")
                .head(List.of(List.of("学员信息-在读学员")))
                .doWrite(List.of(StudentImportService.HEADERS, rows.get(1)));
        StudentImportResultVO withTitle = importService.importStudents(manager(), null, new ByteArrayInputStream(titled.toByteArray()));
        assertEquals(1, withTitle.getTotal(), "标题行不算数据行");
        assertEquals(0, withTitle.getImported(), "标题行不影响表头识别");
        assertEquals(1, withTitle.getUpdated(), "标题行文件同样按姓名+手机号覆盖");

        // 空白模板：表头齐全、数据区为空、附填写说明
        ExportService.FileVO tpl = importService.template();
        assertEquals("学员导入模板.xlsx", tpl.filename());
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(tpl.bytes()))) {
            assertEquals(2, wb.getNumberOfSheets());
            Sheet sheet = wb.getSheetAt(0);
            assertEquals(StudentImportService.HEADERS.size(), sheet.getRow(0).getLastCellNum());
            assertEquals("学员姓名", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("报名时间", sheet.getRow(0).getCell(9).getStringCellValue());
            assertNull(sheet.getRow(1), "模板是空白的");
            assertTrue(wb.getSheetAt(1).getLastRowNum() >= 5, "填写说明");
        }
    }

    // ==================== 6) 学员端课程内容 / 工作台 ====================

    @Test
    void studentSeesUpcomingCoursesWithReward() {
        Coach a = insertCoach("排课教练");
        Student s = insertStudent("看课学员", 10, a.getId());
        Student other = insertStudent("别的学员", 10, a.getId());
        // v1.5.0 起排课是每周循环的班级：只看自己的、今天起 7 天内的课
        insertClass(a, LocalDate.now().plusDays(1), "10:00", "11:30", s.getId());
        insertClass(a, LocalDate.now().plusDays(1), "16:00", "17:00", other.getId());
        configService.update(manager(), SysConfig.KEY_DAILY_POINT_REWARD, "800");

        List<MeCourseVO> list = scheduleService.upcomingOfStudent(s, 7);
        assertEquals(1, list.size(), "只看自己的、今天起 7 天内的课（同一班级一周只出现一次）");
        MeCourseVO c = list.get(0);
        assertEquals(LocalDate.now().plusDays(1).toString(), c.getDate());
        assertEquals("10:00", c.getStartTime());
        assertEquals("11:30", c.getEndTime());
        assertEquals("跆拳道", c.getProject());
        assertEquals("排课教练", c.getCoachName());
        assertEquals(800, c.getReward(), "本次课程奖励取当前配置");
        assertFalse(c.isRewardedToday());

        // 今天签到领过积分后，课程内容标出「今日已领取」
        consume(s.getId());
        assertTrue(scheduleService.upcomingOfStudent(s, 7).get(0).isRewardedToday());
        configService.update(manager(), SysConfig.KEY_DAILY_POINT_REWARD, "300");
    }

    @Test
    void dashboardAlertListCoversAllThreeTiers() {
        Coach a = insertCoach("预警教练");
        Coach b = insertCoach("预警教练二");
        Student low = insertStudent("课时少预警", 2, a.getId());
        Student expired = insertStudent("已到期预警", 10, a.getId());
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, expired.getId()).set(Student::getExpireDate, LocalDate.now().minusDays(3)));
        insertStudent("正常学员", 20, a.getId());

        DashboardVO vo = dashboardService.summary(manager());
        // 回归（QA：学员管理提示预警、工作台无预警）：只触发「课时少」的学员此前不在工作台名单里
        assertEquals(2, vo.getAlertStudents());
        List<DashboardVO.AlertItem> list = vo.getAlertList();
        assertEquals(List.of("已到期预警", "课时少预警"), list.stream().map(DashboardVO.AlertItem::getName).toList(),
                "已到期排最前");
        assertTrue(list.get(0).getExpired());
        assertTrue(list.get(1).getLowLesson());
        assertFalse(list.get(1).getExpired());
        assertFalse(list.get(1).getNearExpire());
        assertEquals("预警教练", list.get(1).getCoachName());
        assertEquals(3, vo.getTotalStudents());
        assertEquals(3, vo.getLowLessonThreshold());
        assertEquals(7, vo.getNearExpireDays());
        // 管理侧消课趋势一次给 90 天（30/60/90 切换）
        assertEquals(90, vo.getTrend().size());

        // 多名教练的姓名顿号拼接
        StudentCoach rel = new StudentCoach();
        rel.setStudentId(low.getId());
        rel.setCoachId(b.getId());
        studentCoachMapper.insert(rel);
        assertEquals("预警教练、预警教练二", dashboardService.summary(manager()).getAlertList().get(1).getCoachName());
    }

    @Test
    void renewalDetailsCanFilterByCoachAndMonth() {
        Coach a = insertCoach("续费甲");
        Coach b = insertCoach("续费乙");
        Student sa = insertStudent("续费甲学员", 5, a.getId());
        Student sb = insertStudent("续费乙学员", 5, b.getId());
        RenewDTO dto = new RenewDTO();
        dto.setPrice(new BigDecimal("1000"));
        dto.setLessonCount(bd(10));
        studentService.renew(manager(), sa.getId(), dto);
        dto.setPrice(new BigDecimal("2000"));
        studentService.renew(manager(), sb.getId(), dto);

        MonthRenewalOverviewVO all = dashboardService.monthRenewals(manager(), null, null);
        assertEquals(2, all.getRecords().size());
        assertEquals(LocalDate.now().toString(), all.getDate());
        assertNull(all.getCoachId());

        MonthRenewalOverviewVO mine = dashboardService.monthRenewals(manager(), null, a.getId());
        assertEquals(1, mine.getRecords().size());
        assertEquals("续费甲学员", mine.getRecords().get(0).getStudentName());
        assertEquals("续费甲", mine.getCoachName());

        // 折线点击跳转到上个月：那个月没有续费
        MonthRenewalOverviewVO lastMonth = dashboardService.monthRenewals(manager(), LocalDate.now().minusMonths(1), null);
        assertEquals(0, lastMonth.getRecords().size());
        assertFalse(lastMonth.getMonthDailyTrend().isEmpty());
        assertEquals(90, lastMonth.getRenewalTrend().size(), "近 90 天趋势照常返回");
        // 教练无权查看续费详情
        assertThrows(BusinessException.class, () -> dashboardService.monthRenewals(coach(a.getId()), null, null));
    }
}
