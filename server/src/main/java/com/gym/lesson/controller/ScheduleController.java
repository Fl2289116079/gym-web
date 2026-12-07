package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.ScheduleUpsertDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ScheduleService;
import com.gym.lesson.vo.ScheduleVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 排课（PRD 4.14 FR-16）：教练只看/只排自己的课，分馆长/超管可给任意在职教练排课。
 * 教练工作台的「今日/明日上课提醒」读自这里的数据。
 */
@RestController
@RequestMapping("/api/v1/schedule")
@RequiredArgsConstructor
public class ScheduleController {

    private final ScheduleService scheduleService;
    private final Auth auth;

    /** 某天课表（教练固定看本人；管理侧可用 coachId 只看某位教练） */
    @GetMapping
    public Result<List<ScheduleVO>> list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long coachId) {
        LoginUser op = auth.current();
        return Result.ok(scheduleService.listOfDay(date, coachId, op));
    }

    /** 新增排课（含每周重复），返回生成的节数 */
    @PostMapping
    public Result<Integer> create(@Valid @RequestBody ScheduleUpsertDTO dto) {
        LoginUser op = auth.current();
        return Result.ok(scheduleService.create(op, dto));
    }

    /** 取消一节课 */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        LoginUser op = auth.current();
        scheduleService.delete(op, id);
        return Result.ok();
    }
}
