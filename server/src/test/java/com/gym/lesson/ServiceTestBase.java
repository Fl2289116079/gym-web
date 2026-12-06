package com.gym.lesson;

import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.LessonAdjustLog;
import com.gym.lesson.entity.OperationLog;
import com.gym.lesson.entity.RenewalRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.LessonAdjustLogMapper;
import com.gym.lesson.mapper.OperationLogMapper;
import com.gym.lesson.mapper.PointLogMapper;
import com.gym.lesson.mapper.RenewalRecordMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;

/**
 * 服务层测试基类：H2 内存库 + 每用例前清空业务数据，保证用例独立。
 * （不依赖 Sa-Token 登录态：服务方法均显式传入 LoginUser 操作者。）
 */
@SpringBootTest
@ActiveProfiles("test")
abstract class ServiceTestBase {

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

    @BeforeEach
    void cleanBusinessTables() {
        pointLogMapper.delete(null);
        consumptionMapper.delete(null);
        renewalMapper.delete(null);
        adjustMapper.delete(null);
        logMapper.delete(null);
        studentMapper.delete(null);
        userMapper.delete(null);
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

    /** 直插入一条学员（绕过表单校验，聚焦被测逻辑） */
    protected Student insertStudent(String name, int lessonCount, Long coachId) {
        Student s = new Student();
        s.setBranchId(1L);
        s.setName(name);
        s.setBirthDate(LocalDate.of(2015, 1, 1));
        s.setParentPhone("13800000000");
        s.setProject("跆拳道");
        s.setLessonCount(lessonCount);
        s.setExpireDate(LocalDate.now().plusMonths(6));
        s.setLessonType("1小时/次");
        s.setRegistrationPrice(new java.math.BigDecimal("1000.00"));
        s.setCoachId(coachId);
        s.setRemark("");
        s.setIsArchived(0);
        studentMapper.insert(s);
        return s;
    }
}
