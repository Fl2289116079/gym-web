package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.DashboardService;
import com.gym.lesson.vo.DashboardVO;
import com.gym.lesson.vo.MonthRenewalOverviewVO;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/** 工作台看板（PRD FR-02 / 4.2）：汇总指标一次拉取，前端 30 秒轮询 */
@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;
    private final Auth auth;

    /** 汇总：今日消课/在册/预警/本月续费 + 近 90 天趋势（前端按 30/60/90 天切换）+ 预警名单 */
    @GetMapping("/summary")
    public Result<DashboardVO> summary() {
        LoginUser op = auth.current();
        return Result.ok(dashboardService.summary(op));
    }

    /**
     * 续费详情（v1.3.0，工作台第 4 张卡进入）：折线图 + 当月续费学员明细。
     * v1.4.0：date 指定看哪个月（工作台续费折线点击某天跳转过来，默认本月）；coachId 只看某位教练名下学员。
     */
    @GetMapping("/month-renewals")
    public Result<MonthRenewalOverviewVO> monthRenewals(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM-dd") LocalDate date,
            @RequestParam(required = false) Long coachId) {
        LoginUser op = auth.requireManager();
        return Result.ok(dashboardService.monthRenewals(op, date, coachId));
    }
}
