package com.gym.lesson.dto;

import com.gym.lesson.common.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 消课记录查询（分页 + 导出共用）。start/end 为闭区间日期，服务层转为
 * [start 00:00:00, end+1 00:00:00) 半开时间区间，不依赖数据库日期函数。
 * scopeCoachId 由服务层按数据范围注入（教练只见所带学员）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RecordQueryDTO extends PageParam {

    private Long studentId;

    /** 学员姓名模糊匹配（v1.2.0）；与 studentId 可叠加，且始终受数据范围约束 */
    private String studentName;

    /** 任课教练筛选（发起这次消课的教练） */
    private Long coachId;

    /** 所属教练筛选（v1.4.0）：学员当前归属该教练，不区分这次消课由谁发起 */
    private Long ownerCoachId;

    /** 仅显示预警学员的记录（v1.4.0 检索目录）：学员当前触发三档预警任一档 */
    private Boolean alertOnly;

    private String project;

    /** 来源筛选：BATCH / AUTO / SCAN / IMPORT */
    private String source;

    /** 查询起始日期（含） */
    private LocalDate start;

    /** 查询截止日期（含） */
    private LocalDate end;

    // ---- 以下由服务层注入，前端不传 ----
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Long scopeCoachId;
    /** 预警口径的两个阈值（alertOnly 时由服务层按当前配置填入，SQL 不写死数字） */
    private Integer lowLessonThreshold;
    private LocalDate nearExpireDeadline;
}
