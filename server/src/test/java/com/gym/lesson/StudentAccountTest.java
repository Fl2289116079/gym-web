package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.dto.StudentUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.OperationLog;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.service.SysUserService;
import com.gym.lesson.vo.CreatedAccountVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 学员账号规则（v1.2.0，PRD 3.3 规则 1）：登录名为姓名、初始密码统一 123、新增学员时自动开通；
 * 重名自动加序号；改名时账号跟随；教练可新增学员但归属固定为本人。
 */
class StudentAccountTest extends ServiceTestBase {

    @Autowired
    private StudentService studentService;
    @Autowired
    private SysUserService userService;

    private StudentUpsertDTO dto(String name, Long coachId) {
        StudentUpsertDTO d = new StudentUpsertDTO();
        d.setName(name);
        d.setParentPhone("13811112222");
        d.setProject("跆拳道");
        d.setLessonCount(bd(5));
        d.setRegistrationPrice(new BigDecimal("2000.00"));
        d.setExpireDate(LocalDate.now().plusMonths(3));
        d.setLessonType("1小时/次");
        d.setCoachId(coachId);
        return d;
    }

    private String accountNameOf(Long studentId) {
        SysUser account = userService.accountOfStudent(studentId);
        return account == null ? null : account.getUsername();
    }

    @Test
    void createOpensAccountNamedByStudent() {
        Coach c = insertCoach("王教练");
        Long id = studentService.create(manager(), dto("张伟", c.getId()));

        SysUser account = userService.accountOfStudent(id);
        assertEquals("张伟", account.getUsername(), "学员账号即姓名");
        assertEquals(RoleConst.STUDENT, account.getRole());
        assertEquals(id, account.getStudentId());
        assertTrue(BCrypt.checkpw(SysUserService.STUDENT_DEFAULT_PASSWORD, account.getPassword()),
                "学员账号初始密码统一为 123");

        // 学员列表带出账号名与状态；「账号状态」筛选以 sys_user 为准
        List<com.gym.lesson.vo.StudentVO> rows = studentService.page(new StudentQueryDTO(), manager()).getList();
        assertEquals("张伟", rows.get(0).getAccountName());
        assertEquals(1, rows.get(0).getAccountStatus());
        StudentQueryDTO opened = new StudentQueryDTO();
        opened.setAccountStatus(1);
        assertEquals(1, studentService.page(opened, manager()).getTotal());
        StudentQueryDTO notOpened = new StudentQueryDTO();
        notOpened.setAccountStatus(0);
        assertEquals(0, studentService.page(notOpened, manager()).getTotal());

        // 管理侧账号仍沿用手机号 + 123456：默认密码规则不因学员账号放宽
        assertFalse(SysUserService.isPasswordAcceptable(RoleConst.COACH, "123"));
        assertFalse(SysUserService.isPasswordAcceptable(RoleConst.BRANCH_ADMIN, "1234"));
        assertTrue(SysUserService.isPasswordAcceptable(RoleConst.COACH, "123456"));
        assertTrue(SysUserService.isPasswordAcceptable(RoleConst.STUDENT, "123"));
        assertFalse(SysUserService.isPasswordAcceptable(RoleConst.STUDENT, "12"), "学员自改密码仍须 ≥6 位");
        assertTrue(SysUserService.isPasswordAcceptable(RoleConst.STUDENT, "123456"));
    }

    @Test
    void duplicateNamesAreNumbered() {
        Coach c = insertCoach("重名教练");
        Long first = studentService.create(manager(), dto("张伟", c.getId()));
        Long second = studentService.create(manager(), dto("张伟", c.getId()));
        Long third = studentService.create(manager(), dto("张伟", c.getId()));

        assertEquals("张伟", accountNameOf(first));
        assertEquals("张伟2", accountNameOf(second));
        assertEquals("张伟3", accountNameOf(third));

        // 已占用姓名 + 序号本身也被占用时继续往后编
        studentService.create(manager(), dto("李四", c.getId()));
        studentService.create(manager(), dto("李四2", c.getId()));
        Long another = studentService.create(manager(), dto("李四", c.getId()));
        assertEquals("李四3", accountNameOf(another));
    }

    @Test
    void renameSyncsAccountName() {
        Coach c = insertCoach("改名教练");
        studentService.create(manager(), dto("张伟", c.getId()));
        Long second = studentService.create(manager(), dto("张伟", c.getId()));
        assertEquals("张伟2", accountNameOf(second));

        studentService.update(manager(), second, dto("李四", c.getId()));
        assertEquals("李四", accountNameOf(second), "改姓名后账号跟随");
        assertEquals("李四", userService.accountOfStudent(second).getRealName());

        // 改回一个已被占用的姓名：重新按重名规则编号
        studentService.update(manager(), second, dto("张伟", c.getId()));
        assertEquals("张伟2", accountNameOf(second));
    }

    @Test
    void openAccountForLegacyStudentOnlyOnce() {
        Coach c = insertCoach("老学员教练");
        Student legacy = insertStudent("老学员", 5, c.getId());
        assertNull(accountNameOf(legacy.getId()), "直插的存量学员没有账号");
        CreatedAccountVO vo = studentService.openAccount(manager(), legacy.getId());
        assertEquals("老学员", vo.getUsername());
        assertEquals(SysUserService.STUDENT_DEFAULT_PASSWORD, vo.getInitialPassword());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> studentService.openAccount(manager(), legacy.getId()));
        assertTrue(ex.getMessage().contains("已开通"), "重复开通应被拒绝");

        // 教练不能开通账号
        Student other = insertStudent("待开通学员", 5, c.getId());
        BusinessException forbidden = assertThrows(BusinessException.class,
                () -> studentService.openAccount(coach(c.getId()), other.getId()));
        assertEquals(403, forbidden.getCode());
    }

    @Test
    void coachCreatesStudentUnderSelfOnly() {
        Coach me = insertCoach("甲教练");
        Coach other = insertCoach("乙教练");
        LoginUser coachA = coach(me.getId());

        // 教练新增：入参里的 coachId 不生效，归属固定为本人
        Long id = studentService.create(coachA, dto("教练新增学员", other.getId()));
        Student saved = studentMapper.selectById(id);
        assertEquals(me.getId(), saved.getCoachId());
        assertEquals("教练新增学员", accountNameOf(id), "教练新增的学员同样自动开通账号");

        // 教练不能编辑档案（权限矩阵：只放开了「新增」）
        BusinessException edit = assertThrows(BusinessException.class,
                () -> studentService.update(coachA, id, dto("教练改名", me.getId())));
        assertEquals(403, edit.getCode());

        // 未关联教练档案的教练账号、学员角色都不能新增
        assertEquals(403, assertThrows(BusinessException.class,
                () -> studentService.create(coach(null), dto("无档案教练新增", me.getId()))).getCode());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> studentService.create(studentUser(1L), dto("学员新增", me.getId()))).getCode());
    }

    /** 旧规则下的学员账号：登录名是手机号，密码是当时设置的 */
    private void insertLegacyAccount(String phone, Long studentId, String password, int status) {
        SysUser u = new SysUser();
        u.setUsername(phone);
        u.setPassword(BCrypt.hashpw(password, BCrypt.gensalt()));
        u.setRealName("旧名");
        u.setRole(RoleConst.STUDENT);
        u.setStudentId(studentId);
        u.setBranchId(1L);
        u.setStatus(status);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
    }

    @Test
    void startupAlignsLegacyAccountsToNameRule() {
        Coach c = insertCoach("对齐教练");
        Student legacy = insertStudent("老张", 5, c.getId());
        insertLegacyAccount("13600000001", legacy.getId(), "oldPass12", 0);
        // 两名重名学员都还是手机号账号：改成姓名时按重名规则编号
        Student dup = insertStudent("老张", 5, c.getId());
        insertLegacyAccount("13600000002", dup.getId(), "oldPass12", 1);
        Student none = insertStudent("小李", 5, c.getId());
        Student archived = insertStudent("归档生", 5, c.getId());
        studentMapper.update(null, new LambdaUpdateWrapper<Student>()
                .eq(Student::getId, archived.getId()).set(Student::getIsArchived, 1));

        int aligned = userService.alignStudentAccountsToNameRule();

        assertEquals(3, aligned, "改名 2 个 + 补开 1 个");
        SysUser first = userService.accountOfStudent(legacy.getId());
        assertEquals("老张", first.getUsername());
        assertEquals("老张", first.getRealName());
        assertEquals(0, first.getStatus(), "账号的停用状态保持不变");
        assertTrue(BCrypt.checkpw(SysUserService.STUDENT_DEFAULT_PASSWORD, first.getPassword()), "密码统一重置为 123");
        SysUser second = userService.accountOfStudent(dup.getId());
        assertEquals("老张2", second.getUsername(), "重名自动加序号");
        assertEquals(1, second.getStatus());
        SysUser opened = userService.accountOfStudent(none.getId());
        assertEquals("小李", opened.getUsername());
        assertTrue(BCrypt.checkpw(SysUserService.STUDENT_DEFAULT_PASSWORD, opened.getPassword()));
        assertNull(userService.accountOfStudent(archived.getId()), "已归档学员不补开");

        // 留痕：操作日志里能看到系统做了什么（操作人为空、姓名显示「系统」）
        OperationLog log = logMapper.selectOne(new LambdaQueryWrapper<OperationLog>()
                .like(OperationLog::getDetail, "13600000001"));
        assertTrue(log != null && log.getOperatorId() == null && "系统".equals(log.getRealName())
                && log.getDetail().contains("老张"));

        // 重复执行不再改动：登录名已是姓名的账号不处理，学员之后自己改的密码不会被重置
        first.setPassword(BCrypt.hashpw("myOwnPwd1", BCrypt.gensalt()));
        userMapper.updateById(first);
        assertEquals(0, userService.alignStudentAccountsToNameRule());
        assertTrue(BCrypt.checkpw("myOwnPwd1", userService.accountOfStudent(legacy.getId()).getPassword()));
    }
}
