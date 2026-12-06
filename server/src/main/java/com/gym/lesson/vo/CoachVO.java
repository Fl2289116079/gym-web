package com.gym.lesson.vo;

import lombok.Data;

/** 教练档案行（含账号状态） */
@Data
public class CoachVO {

    private Long id;
    private String name;
    private String phone;
    private String remark;
    private Integer status;
    /** 关联账号 ID（已开通账号） */
    private Long accountId;
    private String accountUsername;
    private Integer accountStatus;
    private Integer studentCount;
    private String createdAt;
}
