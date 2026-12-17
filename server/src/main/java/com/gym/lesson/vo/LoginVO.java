package com.gym.lesson.vo;

import lombok.Data;

/** 登录成功响应 */
@Data
public class LoginVO {

    private String token;
    private String role;
    private String realName;
    private Long userId;
    /** 绑定的教练档案 ID（v1.7.1 分馆长兼任教练；前端据此显示教练视角入口） */
    private Long coachId;
}
