package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.entity.GymBranch;
import com.gym.lesson.mapper.GymBranchMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.BranchVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 分馆（v1.5.0）：数据按分馆隔离后，超管在这里建分馆、改名、停用；
 * 建分馆长账号、建教练时从中选所属分馆。任何登录用户都能读到启用中的分馆（界面显示分馆名用）。
 */
@Service
@RequiredArgsConstructor
public class BranchService {

    private final GymBranchMapper branchMapper;
    private final OperationLogService logService;

    public List<BranchVO> list(LoginUser op) {
        boolean superAdmin = RoleConst.SUPER_ADMIN.equals(op.getRole());
        return branchMapper.selectList(new LambdaQueryWrapper<GymBranch>()
                        .eq(!superAdmin, GymBranch::getStatus, 1)
                        .orderByAsc(GymBranch::getId))
                .stream().map(BranchVO::from).toList();
    }

    public BranchVO create(LoginUser op, String name) {
        assertSuper(op);
        String trimmed = requireName(name);
        if (branchMapper.selectCount(new LambdaQueryWrapper<GymBranch>().eq(GymBranch::getName, trimmed)) > 0) {
            throw BusinessException.bad("已有同名分馆：" + trimmed);
        }
        GymBranch b = new GymBranch();
        b.setName(trimmed);
        b.setStatus(1);
        branchMapper.insert(b);
        logService.record(op, "BRANCH_CREATE", trimmed, "新建分馆：" + trimmed);
        return BranchVO.from(b);
    }

    /** 改名 / 启停。停用后该分馆长仍能登录看本馆数据，只是不能再被选为新建账号的分馆 */
    public BranchVO update(LoginUser op, Long id, String name, Integer status) {
        assertSuper(op);
        GymBranch b = id == null ? null : branchMapper.selectById(id);
        if (b == null) {
            throw BusinessException.bad("分馆不存在");
        }
        if (name != null && !name.isBlank()) {
            String trimmed = requireName(name);
            if (branchMapper.selectCount(new LambdaQueryWrapper<GymBranch>()
                    .eq(GymBranch::getName, trimmed).ne(GymBranch::getId, id)) > 0) {
                throw BusinessException.bad("已有同名分馆：" + trimmed);
            }
            b.setName(trimmed);
        }
        if (status != null && (id != 1L || status == 1)) {
            // 第一个分馆是默认总馆，不能停用：超管与演示账号都在它名下
            b.setStatus(status == 1 ? 1 : 0);
        }
        branchMapper.updateById(b);
        logService.record(op, "BRANCH_UPDATE", b.getName(), "修改分馆：" + b.getName() + "，状态 " + b.getStatus());
        return BranchVO.from(b);
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank()) {
            throw BusinessException.bad("请填写分馆名称");
        }
        if (name.trim().length() > 50) {
            throw BusinessException.bad("分馆名称不能超过 50 个字");
        }
        return name.trim();
    }

    private void assertSuper(LoginUser op) {
        if (!RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            throw BusinessException.forbidden("仅超级管理员可维护分馆");
        }
    }
}
