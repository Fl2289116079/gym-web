package com.gym.lesson.controller;

import com.gym.lesson.common.PageParam;
import com.gym.lesson.common.PageResult;
import com.gym.lesson.common.Result;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.PointService;
import com.gym.lesson.vo.PointStudentVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 积分栏目（PRD 4.13 FR-15，v1.2.0 新增独立菜单）：在册学员按姓名排序、可按姓名检索，带积分余额。
 * 增减与流水仍走 /students/{id}/points/*。超管/馆长看全馆，教练只看所带学员，学员不可用。
 */
@RestController
@RequestMapping("/api/v1/points")
@RequiredArgsConstructor
public class PointController {

    private final PointService pointService;
    private final Auth auth;

    @GetMapping("/students")
    public Result<PageResult<PointStudentVO>> students(@RequestParam(required = false) String keyword,
                                                       PageParam query) {
        LoginUser op = auth.current();
        return Result.ok(pointService.pageStudents(keyword, query, op));
    }
}
