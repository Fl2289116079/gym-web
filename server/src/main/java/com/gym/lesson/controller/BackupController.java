package com.gym.lesson.controller;

import com.gym.lesson.common.Result;
import com.gym.lesson.dto.MonthlyBackupConfirmDTO;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ExportService;
import com.gym.lesson.service.MonthlyBackupService;
import com.gym.lesson.vo.MonthlyBackupStatusVO;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** 月度学员数据本地备份（v1.3.0）：状态查询、导出全部学员 Excel、手动确认登记；仅分馆长/超管 */
@RestController
@RequestMapping("/api/v1/backup/monthly")
@RequiredArgsConstructor
public class BackupController {

    private final MonthlyBackupService backupService;
    private final Auth auth;

    @GetMapping("/status")
    public Result<MonthlyBackupStatusVO> status() {
        LoginUser op = auth.requireManager();
        return Result.ok(backupService.status(op));
    }

    @GetMapping("/file")
    public void file(HttpServletResponse resp) throws IOException {
        LoginUser op = auth.requireManager();
        ExportService.FileVO file = backupService.generateFile(op);
        String encoded = URLEncoder.encode(file.filename(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        resp.setContentType(file.contentType());
        resp.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        resp.setContentLength(file.bytes().length);
        resp.getOutputStream().write(file.bytes());
        resp.getOutputStream().flush();
    }

    @PostMapping("/confirm")
    public Result<MonthlyBackupStatusVO> confirm(@Valid @RequestBody(required = false) MonthlyBackupConfirmDTO dto) {
        LoginUser op = auth.requireManager();
        return Result.ok(backupService.confirm(op, dto));
    }
}
