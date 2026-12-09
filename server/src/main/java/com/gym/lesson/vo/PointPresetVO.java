package com.gym.lesson.vo;

import com.gym.lesson.entity.PointPreset;
import lombok.Data;

/** 积分自定义快捷项（v1.3.0） */
@Data
public class PointPresetVO {

    private Long id;
    private String name;
    /** 正数=增加，负数=扣减 */
    private Integer delta;
    private Integer sort;

    public static PointPresetVO from(PointPreset p) {
        PointPresetVO v = new PointPresetVO();
        v.setId(p.getId());
        v.setName(p.getName());
        v.setDelta(p.getDelta());
        v.setSort(p.getSort() == null ? 0 : p.getSort());
        return v;
    }
}
