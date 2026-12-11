package com.gym.lesson.controller;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.Result;
import com.gym.lesson.security.Auth;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ExportService;
import com.gym.lesson.service.StudentImportService;
import com.gym.lesson.vo.StudentImportResultVO;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 学员批量导入（v1.6.0 重定义，PRD 4.3）：下载空白模板 + 上传填写好的文件。
 * 仅分馆长/超管；整份文件原子导入，返回逐行的错误清单；重复学员按覆盖更新处理，超管可选目标分馆。
 */
@RestController
@RequestMapping("/api/v1/students")
@RequiredArgsConstructor
public class StudentImportController {

    private final StudentImportService importService;
    private final Auth auth;

    /** 下载空白的标准模板：列出系统录入学员所需的全部类目，另附填写说明 */
    @GetMapping("/import-template")
    public void template(HttpServletResponse resp) throws IOException {
        auth.requireManager();
        writeFile(resp, importService.template());
    }

    /**
     * 导入学员（multipart，字段名 file，.xlsx；超管另传 branchId 指定目标分馆，分馆长固定本馆）。
     * 任意一行有错误则整份不导入，errors 里是逐行原因；
     * 没有错误时返回新增（imported）与覆盖更新（updated）数量及明细。
     */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<StudentImportResultVO> importStudents(@RequestParam("file") MultipartFile file,
                                                        @RequestParam(value = "branchId", required = false) Long branchId) throws IOException {
        LoginUser op = auth.requireManager();
        if (file == null || file.isEmpty()) {
            throw BusinessException.bad("请选择要导入的 Excel 文件");
        }
        return Result.ok(importService.importStudents(op, branchId, file.getInputStream()));
    }

    private void writeFile(HttpServletResponse resp, ExportService.FileVO file) throws IOException {
        String encoded = URLEncoder.encode(file.filename(), StandardCharsets.UTF_8).replace("+", "%20");
        resp.setContentType(file.contentType());
        resp.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        resp.setContentLength(file.bytes().length);
        resp.getOutputStream().write(file.bytes());
        resp.getOutputStream().flush();
    }
}
