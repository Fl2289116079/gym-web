package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 续费记录 */
@Data
@TableName("renewal_record")
public class RenewalRecord {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    /** 续费金额 */
    private BigDecimal price;
    /** 续费课时数 */
    private Integer lessonCount;
    /** 新到期时间（空表示不延长） */
    private LocalDate expireDate;
    private String remark;
    /** 操作账号 */
    private Long operatorId;
    private LocalDateTime renewTime;
}
