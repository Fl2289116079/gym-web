package com.gym.lesson.security;

import lombok.Data;

import java.io.Serializable;

/**
 * 登录用户快照：登录成功后缓存进 Sa-Token 会话，供接口层取用。
 * 数据范围规则（PRD 3.2）：SUPER/BRANCH_ADMIN 管理侧；COACH 仅所带学员；STUDENT 仅本人。
 */
@Data
public class LoginUser implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String role;
    private Long branchId;
    private Long coachId;
    private Long studentId;
    private String realName;
    private String username;
}
