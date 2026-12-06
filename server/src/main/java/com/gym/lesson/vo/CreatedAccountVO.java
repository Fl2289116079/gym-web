package com.gym.lesson.vo;

import lombok.Data;

/** 创建账号结果（含一次性初始密码） */
@Data
public class CreatedAccountVO {

    private Long userId;
    private String username;
    private String realName;
    private String role;
    /** 初始密码：仅此一次返回，请当场抄录/转发 */
    private String initialPassword;
    private Boolean mustChangePwd;
}
