package com.gym.lesson.vo;

import com.gym.lesson.entity.DictItem;
import lombok.Data;

/** 字典项行 */
@Data
public class DictItemVO {

    private Long id;
    private String dictType;
    private String label;
    private Integer sort;
    private Integer status;

    public static DictItemVO from(DictItem d) {
        DictItemVO v = new DictItemVO();
        v.setId(d.getId());
        v.setDictType(d.getDictType());
        v.setLabel(d.getLabel());
        v.setSort(d.getSort());
        v.setStatus(d.getStatus());
        return v;
    }
}
