package com.gym.lesson.vo;

import lombok.Data;

import java.time.LocalDateTime;

/** 账号行（管理端列表） */
@Data
public class AccountVO {

    /** 账号主键（前端 rowKey=userId） */
    private Long userId;
    private String username;
    private String realName;
    private String role;
    private Long branchId;
    private Long coachId;
    private String coachName;
    private Long studentId;
    private String studentName;
    private Integer status;
    private Boolean mustChangePwd;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
}
