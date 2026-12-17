package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.SysUserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * v1.7.1 分馆长兼任教练（PRD 3.3 规则 8），四条关键路径：
 * 创建分馆长账号自动建档绑定、消课归属自己的教练档案、改名同步教练档案、删除账号联动删档案并解绑。
 */
class V171FeaturesTest extends ServiceTestBase {

    @Autowired
    private SysUserService userService;
    @Autowired
    private ConsumptionService consumptionService;

    /** 带登录密码的超管（删除账号要校验超管密码） */
    private LoginUser superOp() {
        SysUser u = new SysUser();
        u.setUsername("13900009997");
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

    /** 超管创建分馆长账号（走真实创建入口，验证自动建档绑定），返回账号行 */
    private SysUser createBoundAdmin() {
        userService.createBranchAdmin(superAdmin(), "13911117777", "兼教馆长", "pw-123456", 1L);
        return userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getUsername, "13911117777"));
    }

    private LoginUser opOf(SysUser u) {
        LoginUser op = new LoginUser();
        op.setId(u.getId());
        op.setRole(u.getRole());
        op.setBranchId(u.getBranchId());
        op.setCoachId(u.getCoachId());
        op.setRealName(u.getRealName());
        op.setUsername(u.getUsername());
        return op;
    }

    @Test
    void createBranchAdminAutoBindsCoachProfile() {
        SysUser u = createBoundAdmin();
        assertNotNull(u.getCoachId(), "创建分馆长账号即自动创建并绑定教练档案");

        Coach c = coachMapper.selectById(u.getCoachId());
        assertNotNull(c, "教练档案已创建");
        assertEquals("兼教馆长", c.getName(), "档案姓名取账号姓名");
        assertEquals("13911117777", c.getPhone(), "档案手机号取登录账号");
        assertEquals(1L, c.getBranchId(), "档案归属同分馆");
        assertEquals(0, c.getIsDeleted());

        assertTrue(opOf(u).isCoach(), "绑定档案的分馆长具备教练身份");
        assertFalse(manager().isCoach(), "未绑定档案的分馆长仍是纯管理身份");

        // 幂等：重复启动回填不重复建档
        userService.bindBranchAdminCoachProfile(u);
        assertEquals(c.getId(), userMapper.selectById(u.getId()).getCoachId(), "已绑定的不再重建");
    }

    @Test
    void boundAdminConsumptionAttributesToOwnCoachProfile() {
        SysUser u = createBoundAdmin();
        Student s = insertStudent("兼教消课学员", 5, null);
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(s.getId()));
        consumptionService.consumeBatch(dto, opOf(u));

        ConsumptionRecord r = consumptionMapper.selectOne(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s.getId()));
        assertNotNull(r);
        assertEquals(u.getCoachId(), r.getCoachId(), "兼教馆长批量消课归属自己的教练档案");

        // 未绑定档案的管理账号保持历史行为：消课记录教练留空
        Student s2 = insertStudent("纯管理消课学员", 5, null);
        BatchConsumeDTO dto2 = new BatchConsumeDTO();
        dto2.setStudentIds(List.of(s2.getId()));
        consumptionService.consumeBatch(dto2, manager());
        ConsumptionRecord r2 = consumptionMapper.selectOne(new LambdaQueryWrapper<ConsumptionRecord>()
                .eq(ConsumptionRecord::getStudentId, s2.getId()));
        assertNotNull(r2);
        assertNull(r2.getCoachId(), "未绑定档案的管理账号消课记录教练留空");
    }

    @Test
    void renameAdminSyncsCoachProfile() {
        SysUser u = createBoundAdmin();
        userService.updateAccount(superAdmin(), u.getId(), null, "改名馆长", null);
        assertEquals("改名馆长", coachMapper.selectById(u.getCoachId()).getName(), "账号改名同步教练档案");
    }

    @Test
    void deleteAdminCascadeCoachProfileAndReleasesStudents() {
        LoginUser superUser = superOp();
        SysUser u = createBoundAdmin();
        Long coachId = u.getCoachId();
        Student s = insertStudent("馆长的学员", 5, coachId);

        userService.deleteAccount(superUser, u.getId(), "super-pass");

        Coach c = coachMapper.selectById(coachId);
        assertNotNull(c);
        assertEquals(1, c.getIsDeleted(), "教练档案随分馆长账号删除");
        assertNull(userMapper.selectById(u.getId()).getCoachId(), "账号教练绑定已解除");
        assertNull(studentMapper.selectById(s.getId()).getCoachId(), "名下学员归属已释放");
    }
}
