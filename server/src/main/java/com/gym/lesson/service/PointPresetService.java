package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.PointPresetDTO;
import com.gym.lesson.entity.PointPreset;
import com.gym.lesson.mapper.PointPresetMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.PointPresetVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 积分自定义快捷设置（v1.3.0）：常用增/减分快捷按钮（名称 + 分值），配置后直接显示在积分页，方便一键增减。
 * 快捷项是全馆共用的配置：增删改仅管理侧（分馆长/超管），与字典/阈值配置同一权限模型；教练只读、只使用。
 */
@Service
@RequiredArgsConstructor
public class PointPresetService {

    private final PointPresetMapper presetMapper;
    private final OperationLogService logService;

    public List<PointPresetVO> list(LoginUser op) {
        assertStaff(op);
        return presetMapper.selectList(new LambdaQueryWrapper<PointPreset>()
                        .orderByAsc(PointPreset::getSort)
                        .orderByAsc(PointPreset::getId))
                .stream().map(PointPresetVO::from).toList();
    }

    public PointPresetVO create(LoginUser op, PointPresetDTO dto) {
        assertManager(op);
        validate(dto);
        PointPreset p = new PointPreset();
        p.setBranchId(op.getBranchId() == null ? 1L : op.getBranchId());
        p.setName(dto.getName().trim());
        p.setDelta(dto.getDelta());
        p.setSort(dto.getSort() == null ? 0 : dto.getSort());
        presetMapper.insert(p);
        logService.record(op, "POINT_PRESET_CREATE", p.getName(),
                "新增积分快捷项：" + p.getName() + "（" + (p.getDelta() > 0 ? "+" : "") + p.getDelta() + "）");
        return PointPresetVO.from(p);
    }

    public PointPresetVO update(LoginUser op, Long id, PointPresetDTO dto) {
        assertManager(op);
        validate(dto);
        PointPreset existing = presetMapper.selectById(id);
        if (existing == null) {
            throw BusinessException.bad("快捷设置不存在");
        }
        PointPreset patch = new PointPreset();
        patch.setId(id);
        patch.setName(dto.getName().trim());
        patch.setDelta(dto.getDelta());
        if (dto.getSort() != null) {
            patch.setSort(dto.getSort());
        }
        presetMapper.updateById(patch);
        existing.setName(patch.getName());
        existing.setDelta(patch.getDelta());
        if (dto.getSort() != null) {
            existing.setSort(dto.getSort());
        }
        logService.record(op, "POINT_PRESET_UPDATE", existing.getName(),
                "修改积分快捷项：" + existing.getName() + "（" + (existing.getDelta() > 0 ? "+" : "") + existing.getDelta() + "）");
        return PointPresetVO.from(existing);
    }

    public void delete(LoginUser op, Long id) {
        assertManager(op);
        PointPreset existing = presetMapper.selectById(id);
        if (existing == null) {
            throw BusinessException.bad("快捷设置不存在");
        }
        presetMapper.deleteById(id);
        logService.record(op, "POINT_PRESET_DELETE", existing.getName(),
                "删除积分快捷项：" + existing.getName());
    }

    private void assertStaff(LoginUser op) {
        if (RoleConst.STUDENT.equals(op.getRole())) {
            throw BusinessException.forbidden("学员无权查看积分快捷设置");
        }
    }

    private void assertManager(LoginUser op) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可维护积分快捷设置");
        }
    }

    private void validate(PointPresetDTO dto) {
        if (dto.getName() == null || dto.getName().isBlank()) {
            throw BusinessException.bad("快捷项名称不能为空");
        }
        if (dto.getName().trim().length() > 50) {
            throw BusinessException.bad("快捷项名称不能超过 50 个字");
        }
        if (dto.getDelta() == null || dto.getDelta() == 0) {
            throw BusinessException.bad("积分变动不能为 0");
        }
        if (Math.abs(dto.getDelta()) > PointService.MANUAL_MAX) {
            throw BusinessException.bad("单次积分变动绝对值不能超过 " + PointService.MANUAL_MAX);
        }
    }
}
