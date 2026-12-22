package com.gym.lesson.vo;

import com.gym.lesson.entity.GymBranch;
import lombok.Data;

/** 分馆（v1.5.0 数据按分馆隔离后，超管在这里维护分馆） */
@Data
public class BranchVO {

    private Long id;
    private String name;
    private Integer status;

    public static BranchVO from(GymBranch b) {
        BranchVO v = new BranchVO();
        v.setId(b.getId());
        v.setName(b.getName());
        v.setStatus(b.getStatus());
        return v;
    }
}
