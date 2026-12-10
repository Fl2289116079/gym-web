package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.CoachUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.entity.GymBranch;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.GymBranchMapper;
import com.gym.lesson.mapper.SysUserMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.AccountDeleteResultVO;
import com.gym.lesson.vo.CoachVO;
import com.gym.lesson.vo.StudentVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 教练与员工管理（PRD FR-04）：创建教练档案并自动开通教练账号；学员指派。
 */
@Service
@RequiredArgsConstructor
public class CoachService {

    private final CoachMapper coachMapper;
    private final GymBranchMapper branchMapper;
    private final SysUserMapper userMapper;
    private final SysUserService userService;
    private final OperationLogService logService;
    private final StudentService studentService;
    private final StudentCoachService studentCoachService;

    /**
     * 教练列表（含账号状态与名下学员数）；已被超管删除的教练不再出现。
     * 分馆长只看到本馆的教练（数据层已按本馆过滤）；超管看全部分馆，branchId 可只看某一个分馆。
     */
    public List<CoachVO> list(LoginUser op, Long branchId) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可查看教练管理");
        }
        List<Coach> coaches = coachMapper.selectList(new LambdaQueryWrapper<Coach>()
                .eq(Coach::getIsDeleted, 0)
                .eq(branchId != null && RoleConst.SUPER_ADMIN.equals(op.getRole()), Coach::getBranchId, branchId)
                .orderByAsc(Coach::getStatus).orderByDesc(Coach::getId));
        if (coaches.isEmpty()) return List.of();

        // 一次性取关联账号与学员数（学员可归属多名教练，各计一次）
        Map<Long, SysUser> accountByCoach = userMapper.selectList(
                        new LambdaQueryWrapper<SysUser>().eq(SysUser::getRole, RoleConst.COACH))
                .stream().filter(u -> u.getCoachId() != null)
                .collect(java.util.stream.Collectors.toMap(SysUser::getCoachId, u -> u, (a, b) -> a));
        Map<Long, Integer> studentCountByCoach = studentCoachService.studentCountByCoach();

        return coaches.stream().map(c -> {
            CoachVO v = new CoachVO();
            v.setId(c.getId());
            v.setBranchId(c.getBranchId());
            v.setName(c.getName());
            v.setPhone(c.getPhone());
            v.setRemark(c.getRemark());
            v.setStatus(c.getStatus());
            v.setStudentCount(studentCountByCoach.getOrDefault(c.getId(), 0));
            v.setCreatedAt(c.getCreatedAt() == null ? null : c.getCreatedAt().toString());
            SysUser account = accountByCoach.get(c.getId());
            if (account != null) {
                v.setAccountId(account.getId());
                v.setAccountUsername(account.getUsername());
                v.setAccountStatus(account.getStatus());
            }
            return v;
        }).toList();
    }

    /** 新建教练：档案 + 教练账号（初始密码仅返回一次） */
    @Transactional(rollbackFor = Exception.class)
    public String create(LoginUser op, CoachUpsertDTO dto) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可创建教练");
        }
        // 教练属于哪个分馆：分馆长建的在本馆；超管可以指定分馆（v1.5.0），不指定取超管自己的分馆
        Long branchId = RoleConst.SUPER_ADMIN.equals(op.getRole()) && dto.getBranchId() != null
                ? dto.getBranchId() : BranchScope.of(op);
        if (branchMapper.selectById(branchId) == null) {
            throw BusinessException.bad("所属分馆不存在");
        }
        Coach c = new Coach();
        c.setBranchId(branchId);
        c.setName(dto.getName().trim());
        c.setPhone(dto.getPhone().trim());
        c.setRemark(dto.getRemark());
        c.setStatus(1);
        coachMapper.insert(c);
        String pwd = userService.createCoachAccount(op, dto.getPhone().trim(), dto.getName().trim(), c.getId(),
                branchId, dto.getInitialPassword());
        logService.record(op, "COACH_CREATE", c.getName(),
                "新建教练 " + c.getName() + "（登录手机号 " + c.getPhone() + "）");
        return pwd;
    }

    /** 编辑教练档案/状态；停用联动停用账号并提示学员改派 */
    @Transactional(rollbackFor = Exception.class)
    public void update(LoginUser op, Long id, CoachUpsertDTO dto, Integer status) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可编辑教练");
        }
        Coach c = coachMapper.selectById(id);
        if (c == null || (c.getIsDeleted() != null && c.getIsDeleted() == 1)) {
            throw BusinessException.bad("教练不存在");
        }
        Coach patch = new Coach();
        patch.setId(id);
        if (dto != null) {
            if (dto.getName() != null && !dto.getName().isBlank()) patch.setName(dto.getName().trim());
            if (dto.getPhone() != null && !dto.getPhone().isBlank()) patch.setPhone(dto.getPhone().trim());
            if (dto.getRemark() != null) patch.setRemark(dto.getRemark());
        }
        if (status != null) patch.setStatus(status);
        coachMapper.updateById(patch);

        if (status != null) {
            SysUser account = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getCoachId, id).eq(SysUser::getRole, RoleConst.COACH));
            if (account != null) {
                userService.setAccountStatus(op, account, status);
            }
            if (status == 0) {
                logService.record(op, "COACH_DISABLE", c.getName(),
                        "停用教练 " + c.getName() + "（账号同步停用，名下学员需改派）");
                return;
            }
        }
        logService.record(op, "COACH_UPDATE", c.getName(), "编辑教练档案：" + c.getName());
    }

    /** 教练名下学员（管理侧或教练本人）；v1.4.0 起学员可归属多名教练，在归属集合里即算名下 */
    public List<StudentVO> studentsOfCoach(Long coachId, LoginUser op) {
        boolean self = RoleConst.COACH.equals(op.getRole())
                && Objects.equals(op.getCoachId(), coachId);
        if (!RoleConst.isManager(op.getRole()) && !self) {
            throw BusinessException.forbidden("仅可查看本人学员");
        }
        // 分馆长只能看本馆教练名下的学员：别的分馆的教练在这里查不到（数据层已过滤）
        if (coachMapper.selectById(coachId) == null) {
            throw BusinessException.forbidden("教练不存在或无权查看");
        }
        return studentService.toVOs(studentCoachService.studentsOfCoach(coachId));
    }

    /**
     * 删除教练（v1.4.0，仅超管，需超管登录密码确认）：删除教练账号，教练档案一并标记删除，
     * 名下学员全部释放（没有其他教练的学员变为「未设置所属教练」），今日及之后的排课一并取消。
     * 想保留数据、只让教练无法登录的，用「停用」。实际处理在 SysUserService#deleteAccount。
     */
    @Transactional(rollbackFor = Exception.class)
    public AccountDeleteResultVO delete(LoginUser op, Long coachId, String password) {
        if (!RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            throw BusinessException.forbidden("仅超级管理员可删除教练账号");
        }
        userService.assertSuperPassword(op, password);
        Coach c = coachMapper.selectById(coachId);
        if (c == null || (c.getIsDeleted() != null && c.getIsDeleted() == 1)) {
            throw BusinessException.bad("教练不存在或已被删除");
        }
        SysUser account = userMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getCoachId, coachId).eq(SysUser::getRole, RoleConst.COACH)
                .last("LIMIT 1"));
        if (account != null) {
            return userService.deleteAccount(op, account.getId(), password);
        }
        // 正常创建的教练都带账号；走到这里的是历史遗留的孤立档案，只做档案删除与学员释放
        AccountDeleteResultVO vo = userService.removeCoachProfile(coachId);
        logService.record(op, "USER_DELETE", c.getName(), "删除教练档案（无关联账号）：" + c.getName()
                + "，释放学员 " + vo.getReleasedStudents() + " 名");
        return vo;
    }
}
