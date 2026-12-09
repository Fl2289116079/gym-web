package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.entity.DictItem;
import com.gym.lesson.mapper.DictItemMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.vo.DictItemVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 数据字典（PRD FR-14）：学习项目 PROJECT / 课时类型 LESSON_TYPE，支持自助增改。
 */
@Service
@RequiredArgsConstructor
public class DictService {

    private final DictItemMapper dictMapper;
    private final OperationLogService logService;

    /** 按类型列出启用项（表单下拉用） */
    public List<DictItemVO> list(String dictType) {
        return list(dictType, false);
    }

    /**
     * @param includeDisabled 是否带上已停用项：字典管理页勾选「显示已停用项」时为 true，
     *                        否则停用的项目一旦停用就从列表里消失，无法再启用（v1.2.0 学习项目调整后需要能找回）
     */
    public List<DictItemVO> list(String dictType, boolean includeDisabled) {
        LambdaQueryWrapper<DictItem> w = new LambdaQueryWrapper<DictItem>()
                .eq(DictItem::getDictType, dictType)
                .eq(!includeDisabled, DictItem::getStatus, 1)
                .orderByAsc(DictItem::getSort);
        return dictMapper.selectList(w).stream().map(DictItemVO::from).toList();
    }

    public void add(LoginUser op, String dictType, String label, int sort) {
        assertSupportedType(dictType);
        Long cnt = dictMapper.selectCount(new LambdaQueryWrapper<DictItem>()
                .eq(DictItem::getDictType, dictType)
                .eq(DictItem::getLabel, label));
        if (cnt != null && cnt > 0) {
            throw BusinessException.bad("字典项已存在：" + label);
        }
        DictItem d = new DictItem();
        d.setDictType(dictType);
        d.setLabel(label);
        d.setSort(sort);
        d.setStatus(1);
        dictMapper.insert(d);
        logService.record(op, "DICT_ADD", dictType, "新增字典项：" + label);
    }

    public void update(LoginUser op, Long id, String label, Integer sort, Integer status) {
        DictItem d = dictMapper.selectById(id);
        if (d == null) {
            throw BusinessException.bad("字典项不存在");
        }
        DictItem patch = new DictItem();
        patch.setId(id);
        if (label != null && !label.isBlank()) patch.setLabel(label);
        if (sort != null) patch.setSort(sort);
        if (status != null) patch.setStatus(status);
        dictMapper.updateById(patch);
        logService.record(op, "DICT_UPDATE", d.getDictType(), "修改字典项：" + d.getLabel());
    }

    /** 校验字典值存在且启用（新增/编辑学员时校验项目与课时类型） */
    public void assertValid(String dictType, String label) {
        Long cnt = dictMapper.selectCount(new LambdaQueryWrapper<DictItem>()
                .eq(DictItem::getDictType, dictType)
                .eq(DictItem::getLabel, label)
                .eq(DictItem::getStatus, 1));
        if (cnt == null || cnt == 0) {
            throw BusinessException.bad("字典值不合法：" + label);
        }
    }

    private void assertSupportedType(String dictType) {
        if (!DictItem.TYPE_PROJECT.equals(dictType) && !DictItem.TYPE_LESSON_TYPE.equals(dictType)) {
            throw BusinessException.bad("不支持的字典类型：" + dictType);
        }
    }
}
