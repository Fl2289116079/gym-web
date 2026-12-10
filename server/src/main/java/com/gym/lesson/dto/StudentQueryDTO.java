package com.gym.lesson.dto;

import com.gym.lesson.common.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 学员列表查询（PRD 4.3 筛选条件） */
@Data
@EqualsAndHashCode(callSuper = true)
public class StudentQueryDTO extends PageParam {

    /** 学习项目（空/全部 = 不过滤） */
    private String project;

    /** 姓名 / 电话关键字 */
    private String keyword;

    /** 仅显示预警学员（三档任一） */
    private Boolean alertOnly;

    /** 账号状态筛选：null 全部；1 已开通；0 未开通（以 sys_user 的学员账号为准） */
    private Integer accountStatus;

    /** 分馆筛选（v1.5.0，仅超管有效）：分馆长的查询已在数据层限定为本馆 */
    private Long branchId;
}
