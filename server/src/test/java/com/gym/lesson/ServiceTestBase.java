package com.gym.lesson;

import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleClassStudent;
import com.gym.lesson.entity.LessonAdjustLog;
import com.gym.lesson.entity.OperationLog;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.NotificationMapper;
import com.gym.lesson.mapper.ScheduleBookingMapper;
import com.gym.lesson.mapper.ScheduleClassMapper;
import com.gym.lesson.mapper.ScheduleClassStudentMapper;
import com.gym.lesson.mapper.ScheduleLeaveMapper;
import com.gym.lesson.mapper.ScheduleLessonMapper;
import com.gym.lesson.mapper.ScheduleLessonStudentMapper;
import com.gym.lesson.mapper.DataSnapshotMapper;
import com.gym.lesson.mapper.LessonAdjustLogMapper;
import com.gym.lesson.mapper.OperationLogMapper;
import com.gym.lesson.mapper.PointLogMapper;
import com.gym.lesson.mapper.PointPresetMapper;
import com.gym.lesson.mapper.RenewalRecordMapper;
import com.gym.lesson.mapper.StudentBackupLogMapper;
import com.gym.lesson.mapper.StudentCoachMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import org.junit.jupiter.api.BeforeEach;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 服务层测试基类：H2 内存库 + 每用例前清空业务数据，保证用例独立。
 * （不依赖 Sa-Token 登录态：服务方法均显式传入 LoginUser 操作者。）
 */
@SpringBootTest
@ActiveProfiles("test")
abstract class ServiceTestBase {

    /** 课时断言：DECIMAL(6,1) 与算术结果的 scale 可能不同，统一按数值比较（v1.9.0 支持 0.5 步进） */
    protected static void assertLessons(int expected, BigDecimal actual) {
        assertEquals(0, com.gym.lesson.common.LessonHours.nvl(actual).compareTo(BigDecimal.valueOf(expected)),
                "课时应为 " + expected + "，实际 " + actual);
    }

    /** 带消息的课时断言 */
    protected static void assertLessons(int expected, BigDecimal actual, String message) {
        assertEquals(0, com.gym.lesson.common.LessonHours.nvl(actual).compareTo(BigDecimal.valueOf(expected)), message);
    }

    /** 小数课时断言（v1.9.0 支持 0.5 步进，如 "8.5"） */
    protected static void assertLessons(String expected, BigDecimal actual) {
        assertEquals(0, com.gym.lesson.common.LessonHours.nvl(actual).compareTo(new BigDecimal(expected)),
                "课时应为 " + expected + "，实际 " + actual);
    }

    /** 小数课时断言（带消息） */
    protected static void assertLessons(String expected, BigDecimal actual, String message) {
        assertEquals(0, com.gym.lesson.common.LessonHours.nvl(actual).compareTo(new BigDecimal(expected)), message);
    }

    protected static BigDecimal bd(int v) {
        return BigDecimal.valueOf(v);
    }

    @Autowired
    protected StudentMapper studentMapper;
    @Autowired
    protected ConsumptionRecordMapper consumptionMapper;
    @Autowired
    protected RenewalRecordMapper renewalMapper;
    @Autowired
    protected LessonAdjustLogMapper adjustMapper;
    @Autowired
    protected OperationLogMapper logMapper;
    @Autowired
    protected PointLogMapper pointLogMapper;
    @Autowired
    protected SysUserMapper userMapper;
    @Autowired
    protected CoachMapper coachMapper;
    @Autowired
    protected ScheduleClassMapper classMapper;
    @Autowired
    protected ScheduleClassStudentMapper classStudentMapper;
    @Autowired
    protected ScheduleLessonMapper lessonMapper;
    @Autowired
    protected ScheduleLessonStudentMapper lessonStudentMapper;
    @Autowired
    protected ScheduleLeaveMapper leaveMapper;
    @Autowired
    protected ScheduleBookingMapper bookingMapper;
    @Autowired
    protected NotificationMapper notificationMapper;
    @Autowired
    protected PointPresetMapper pointPresetMapper;
    @Autowired
    protected StudentBackupLogMapper studentBackupLogMapper;
    @Autowired
    protected DataSnapshotMapper dataSnapshotMapper;
    @Autowired
    protected StudentCoachMapper studentCoachMapper;

    /** 教练联系电话序号：coach.phone 没有唯一约束，编号只为排查方便 */
    private final AtomicInteger coachSeq = new AtomicInteger();

    @BeforeEach
    void cleanBusinessTables() {
        notificationMapper.delete(null);
        lessonStudentMapper.delete(null);
        lessonMapper.delete(null);
        bookingMapper.delete(null);
        leaveMapper.delete(null);
        classStudentMapper.delete(null);
        classMapper.delete(null);
        pointLogMapper.delete(null);
        pointPresetMapper.delete(null);
        studentBackupLogMapper.delete(null);
        dataSnapshotMapper.delete(null);
        consumptionMapper.delete(null);
        renewalMapper.delete(null);
        adjustMapper.delete(null);
        logMapper.delete(null);
        studentCoachMapper.delete(null);
        studentMapper.delete(null);
        userMapper.delete(null);
        coachMapper.delete(null);
    }

    /** 超级管理员操作者 */
    protected LoginUser superAdmin() {
        LoginUser u = new LoginUser();
        u.setId(996L);
        u.setRole(RoleConst.SUPER_ADMIN);
        u.setBranchId(1L);
        u.setRealName("测试超管");
        u.setUsername("13800000000");
        return u;
    }

    /** 管理侧操作者（分馆长） */
    protected LoginUser manager() {
        LoginUser u = new LoginUser();
        u.setId(999L);
        u.setRole(RoleConst.BRANCH_ADMIN);
        u.setBranchId(1L);
        u.setRealName("测试分馆长");
        u.setUsername("13900000000");
        return u;
    }

    /** 教练操作者 */
    protected LoginUser coach(Long coachId) {
        LoginUser u = new LoginUser();
        u.setId(998L);
        u.setRole(RoleConst.COACH);
        u.setBranchId(1L);
        u.setCoachId(coachId);
        u.setRealName("测试教练");
        u.setUsername("13700000000");
        return u;
    }

    /** 学员操作者 */
    protected LoginUser studentUser(Long studentId) {
        LoginUser u = new LoginUser();
        u.setId(997L);
        u.setRole(RoleConst.STUDENT);
        u.setBranchId(1L);
        u.setStudentId(studentId);
        u.setRealName("测试学员");
        u.setUsername("13600000000");
        return u;
    }

    /** 直插入一名在职教练（新增学员时「所属教练必填」，服务层会校验教练存在且在职） */
    protected Coach insertCoach(String name) {
        Coach c = new Coach();
        c.setBranchId(1L);
        c.setName(name);
        c.setPhone("1370" + String.format("%07d", coachSeq.incrementAndGet()));
        c.setStatus(1);
        c.setRemark("");
        coachMapper.insert(c);
        return c;
    }

    /** 直插入一条学员（绕过表单校验，聚焦被测逻辑）；普通课时卡，不开通账号 */
    protected Student insertStudent(String name, int lessonCount, Long coachId) {
        Student s = new Student();
        s.setBranchId(1L);
        s.setName(name);
        s.setBirthDate(LocalDate.of(2015, 1, 1));
        s.setParentPhone("13800000000");
        s.setProject("跆拳道");
        s.setLessonCount(BigDecimal.valueOf(lessonCount));
        s.setUnlimited(0);
        s.setExpireDate(LocalDate.now().plusMonths(6));
        s.setLessonType("1小时/次");
        s.setRegistrationPrice(new BigDecimal("1000.00"));
        s.setCoachId(coachId);
        s.setRemark("");
        s.setIsArchived(0);
        studentMapper.insert(s);
        return s;
    }

    /** 直插入一条不限次卡学员（课时余额恒为 0） */
    protected Student insertUnlimitedStudent(String name, Long coachId) {
        Student s = insertStudent(name, 0, coachId);
        studentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Student>()
                .eq(Student::getId, s.getId()).set(Student::getUnlimited, 1));
        s.setUnlimited(1);
        return s;
    }

    /** 直插入一个每周上课的班级（v1.5.0）：周几取 date 那天；学员在上这节课的前 1 小时已在班里 */
    protected ScheduleClass insertClass(Coach coach, LocalDate date, String start, String end, Long... studentIds) {
        ScheduleClass c = new ScheduleClass();
        c.setBranchId(coach.getBranchId() == null ? 1L : coach.getBranchId());
        c.setCoachId(coach.getId());
        c.setProject("跆拳道");
        c.setWeekday(date.getDayOfWeek().getValue());
        c.setStartTime(java.time.LocalTime.parse(start));
        c.setEndTime(java.time.LocalTime.parse(end));
        c.setStatus(1);
        c.setValidFrom(LocalDate.now().minusMonths(1));
        classMapper.insert(c);
        for (Long sid : studentIds) {
            ScheduleClassStudent m = new ScheduleClassStudent();
            m.setBranchId(c.getBranchId());
            m.setClassId(c.getId());
            m.setStudentId(sid);
            m.setCreatedAt(date.atTime(c.getStartTime()).minusHours(1));
            classStudentMapper.insert(m);
        }
        return c;
    }

    /** 直插入一条消课记录（默认本次消课 1 节；列默认值即 1，这里显式写出便于阅读） */
    protected ConsumptionRecord insertRecord(Long studentId, int before, int after) {
        ConsumptionRecord r = new ConsumptionRecord();
        r.setStudentId(studentId);
        r.setBeforeCount(BigDecimal.valueOf(before));
        r.setAfterCount(BigDecimal.valueOf(after));
        r.setLessonCount(BigDecimal.valueOf(Math.max(before - after, 1)));
        r.setLessonType("1小时/次");
        r.setProject("跆拳道");
        r.setSource("BATCH");
        consumptionMapper.insert(r);
        return r;
    }
}
