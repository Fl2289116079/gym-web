package com.gym.lesson.vo;

import lombok.Data;

/** 登录成功响应 */
@Data
public class LoginVO {

    private String token;
    private String role;
    private String realName;
    private Long userId;
    /** 首次登录（初始密码）强制改密 */
    private Boolean mustChangePwd;
}
