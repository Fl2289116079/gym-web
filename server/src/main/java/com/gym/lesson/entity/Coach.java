package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 教练员工档案 */
@Data
@TableName("coach")
public class Coach {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long branchId;
    private String name;
    private String phone;
    /** 1 在职 0 离职停用 */
    private Integer status;
    /** 已删除（v1.4.0）：随教练账号一起被超管删除；名下学员全部释放，历史消课记录仍显示教练姓名 */
    private Integer isDeleted;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
