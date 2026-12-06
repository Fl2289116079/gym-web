package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.ChangePasswordDTO;
import com.gym.lesson.dto.LoginDTO;
import com.gym.lesson.dto.ResetPasswordDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 认证接口（PRD FR-01） */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final Auth auth;

    @PostMapping("/login")
    public Result<com.gym.lesson.vo.LoginVO> login(@Valid @RequestBody LoginDTO dto) {
        return Result.ok(authService.login(dto));
    }

    @PostMapping("/logout")
    public Result<Void> logout() {
        authService.logout();
        return Result.ok();
    }

    /** 修改本人密码（首登强制改密也走此接口） */
    @PutMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordDTO dto) {
        authService.changePassword(dto);
        return Result.ok();
    }

    /** 重置他人密码（超管/分管长，权限矩阵见 AuthService#resetPassword） */
    @PostMapping("/reset-password")
    public Result<Void> resetPassword(@Valid @RequestBody ResetPasswordDTO dto) {
        authService.resetPassword(dto.getTargetUserId(), dto.getNewPassword(), auth.current());
        return Result.ok();
    }
}
