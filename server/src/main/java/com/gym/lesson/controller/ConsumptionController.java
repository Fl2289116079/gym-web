package com.gym.lesson.controller;

import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.RecordLeaveDTO;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.ScheduleBookingService;
import com.gym.lesson.vo.ConsumeResultVO;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.PrecheckItemVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 消课（PRD FR-07 批量消课 / FR-09 记录查询） */
@RestController
@RequestMapping("/api/v1/consumptions")
@RequiredArgsConstructor
public class ConsumptionController {

    private final ConsumptionService consumptionService;
    private final ScheduleBookingService scheduleBookingService;
    private final Auth auth;

    /** 消课前预检（确认弹窗数据：当日已消课次数、预警标记、是否可消、是否不限次） */
    @PostMapping("/precheck")
    public Result<List<PrecheckItemVO>> precheck(@Valid @RequestBody BatchConsumeDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(consumptionService.precheck(dto.resolveIds(), op));
    }

    /** 批量消课（整批事务，任一不足全部回滚；items 可逐人指定本次消课数，缺省每人 1 节） */
    @PostMapping("/batch")
    public Result<List<ConsumeResultVO>> batch(@Valid @RequestBody BatchConsumeDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(consumptionService.consumeBatch(dto, op));
    }

    /** 消课记录分页查询（学员/姓名/日期/教练/项目/来源筛选；教练限所带学员） */
    @GetMapping
    public Result<PageResult<ConsumptionVO>> page(RecordQueryDTO query) {
        LoginUser op = auth.current();
        return Result.ok(consumptionService.page(query, op));
    }

    /** 今日已消课人次（一次签到计 1 人次；教练=所带学员；管理侧=全馆；前端直接当数字用） */
    @GetMapping("/today")
    public Result<Long> today() {
        LoginUser op = auth.current();
        return Result.ok(consumptionService.todayCount(op));
    }

    /**
     * 消课记录页补记请假（v1.10.0，V1.10.0 需求文档）：对自动签到产生的记录直接点请假，
     * 退回当时扣的课时与积分、删除该条记录、课次名单改记请假。教练限所带学员，管理侧按分馆。
     */
    @PostMapping("/{id}/leave")
    public Result<String> leaveRecord(@PathVariable Long id, @Valid @RequestBody(required = false) RecordLeaveDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(scheduleBookingService.leaveByRecord(op, id, dto == null ? null : dto.getReason()));
    }

    /**
     * 撤回手动消课记录（v2.2.0，V2.2.0 需求文档）：对批量消课产生的记录直接撤回，
     * 退回当时扣的课时与积分、删除该条记录。自动签到记录请走 /{id}/leave 补记请假。
     */
    @PostMapping("/{id}/revoke")
    public Result<String> revoke(@PathVariable Long id) {
        LoginUser op = auth.current();
        return Result.ok(consumptionService.revokeBatch(op, id));
    }
}
