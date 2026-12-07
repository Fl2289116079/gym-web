package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ReportService;
import com.gym.lesson.vo.ActiveStudentVO;
import com.gym.lesson.vo.ConsumptionReportVO;
import com.gym.lesson.vo.RenewalReportVO;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** 经营汇总报表（PRD FR-10 / 4.9）：消课汇总、续费汇总、学员活跃度；仅分馆长/超管 */
@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
public class ReportController {

    private final ReportService reportService;
    private final Auth auth;

    /** 消课汇总：时间段 × 项目（groupBy=project，默认）或 × 教练（groupBy=coach） */
    @GetMapping("/consumption")
    public Result<List<ConsumptionReportVO>> consumption(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end,
            @RequestParam(defaultValue = "project") String groupBy) {
        LoginUser op = auth.requireManager();
        return Result.ok(reportService.consumption(start, end, groupBy, op));
    }

    /** 续费汇总：时间段内按月汇总 */
    @GetMapping("/renewal")
    public Result<List<RenewalReportVO>> renewal(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end) {
        LoginUser op = auth.requireManager();
        return Result.ok(reportService.renewal(start, end, op));
    }

    /** 学员活跃度：全部在册学员在时间段内的签到次数与最近一次上课时间 */
    @GetMapping("/active")
    public Result<List<ActiveStudentVO>> active(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate end) {
        LoginUser op = auth.requireManager();
        return Result.ok(reportService.active(start, end, op));
    }
}
