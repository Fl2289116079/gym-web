package com.gym.lesson.controller;

import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ExportService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** 数据导出（PRD FR-11，浏览器下载） */
@RestController
@RequestMapping("/api/v1/export")
@RequiredArgsConstructor
public class ExportController {

    private final ExportService exportService;
    private final Auth auth;

    /** 学员名单 Excel / CSV（默认 Excel，PRD 4.10 规则 1；跟随当前筛选条件） */
    @GetMapping("/students")
    public void students(com.gym.lesson.dto.StudentQueryDTO query,
                         @RequestParam(defaultValue = "xlsx") String format,
                         HttpServletResponse resp) throws IOException {
        LoginUser op = auth.requireManager();
        ExportService.FileVO file = exportService.exportStudents(format, query, op);
        writeFile(resp, file);
    }

    /** 消课记录 Excel / CSV（默认 Excel；跟随当前筛选条件） */
    @GetMapping("/records")
    public void records(com.gym.lesson.dto.RecordQueryDTO query,
                         @RequestParam(defaultValue = "xlsx") String format,
                         HttpServletResponse resp) throws IOException {
        LoginUser op = auth.requireManager();
        ExportService.FileVO file = exportService.exportRecords(format, query, op);
        writeFile(resp, file);
    }

    /**
     * 消课记录明细导出（v1.4.0，xlsx）：消课记录页「导出」与学员详情「导出全部消课记录」共用。
     * 跟随筛选条件：批量检索结果，或单个学员（studentId）的全部记录。
     */
    @GetMapping("/consumptions")
    public void consumptions(com.gym.lesson.dto.RecordQueryDTO query,
                             HttpServletResponse resp) throws IOException {
        LoginUser op = auth.requireManager();
        ExportService.FileVO file = exportService.exportConsumptions(query, op);
        writeFile(resp, file);
    }

    /** 综合报表 Excel（双 Sheet：学员名单 + 最近 1 年消课记录，沿用单机版） */
    @GetMapping("/report")
    public void report(HttpServletResponse resp) throws IOException {
        LoginUser op = auth.requireManager();
        ExportService.FileVO file = exportService.exportReport(op);
        writeFile(resp, file);
    }

    private void writeFile(HttpServletResponse resp, ExportService.FileVO file) throws IOException {
        String encoded = URLEncoder.encode(file.filename(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        resp.setContentType(file.contentType());
        resp.setHeader("Content-Disposition",
                "attachment; filename*=UTF-8''" + encoded);
        resp.setContentLength(file.bytes().length);
        resp.getOutputStream().write(file.bytes());
        resp.getOutputStream().flush();
    }
}
