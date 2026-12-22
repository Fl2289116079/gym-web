package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 系统账号（四级角色统一，PRD 附录 B sys_user） */
@Data
@TableName("sys_user")
public class SysUser {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 登录账号：教练/分馆长/超管为手机号，学员为姓名（v1.2.0，重名自动加序号） */
    private String username;
    /** BCrypt 哈希 */
    private String password;
    private String realName;
    /** SUPER_ADMIN/BRANCH_ADMIN/COACH/STUDENT */
    private String role;
    private Long branchId;
    /** 教练档案 ID（角色=COACH） */
    private Long coachId;
    /** 学员档案 ID（角色=STUDENT） */
    private Long studentId;
    /** 1 启用 0 停用 */
    private Integer status;
    /** 已删除（v1.4.0）：1=超管已删除该账号。登录拒绝、列表隐藏；行保留是为了让历史记录仍能按 ID 取到姓名 */
    private Integer isDeleted;
    private Integer loginFailCnt;
    private LocalDateTime lockedUntil;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
