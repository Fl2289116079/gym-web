package com.gym.lesson;

import cn.dev33.satoken.secure.BCrypt;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.RoleConst;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 导出格式（PRD 4.10 规则 1）：学员名单、消课记录默认导出 Excel，CSV 保留为可选。
 * 在接口层钉住 format 取值 xlsx / csv（既是入参也是文件后缀）——
 * 曾因前端传 excel、后端只认 xlsx，选「Excel」导出拿到的实际是 CSV 内容。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ExportFormatTest extends ServiceTestBase {

    private static final String XLSX_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    @Autowired
    private TestRestTemplate rest;

    /** 种入分馆长并登录，返回带 token 的请求头；每个用例只调用一次（@BeforeEach 已清空账号表） */
    @SuppressWarnings("unchecked")
    private HttpHeaders adminHeaders() {
        SysUser u = new SysUser();
        u.setUsername("13900000000");
        u.setPassword(BCrypt.hashpw("admin123", BCrypt.gensalt()));
        u.setRealName("分馆长");
        u.setRole(RoleConst.BRANCH_ADMIN);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);

        Map<String, Object> body = Map.of("username", "13900000000", "password", "admin123");
        Map<String, Object> resp = rest.postForEntity("/api/v1/auth/login", body, Map.class).getBody();
        assertEquals(0, resp.get("code"), "登录应成功：" + resp);
        HttpHeaders headers = new HttpHeaders();
        headers.add("satoken", (String) ((Map<String, Object>) resp.get("data")).get("token"));
        return headers;
    }

    private ResponseEntity<byte[]> get(HttpHeaders headers, String path) {
        return rest.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
    }

    private static String contentType(ResponseEntity<byte[]> resp) {
        return String.valueOf(resp.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
    }

    /** Content-Disposition 里的文件名（接口用 filename* 下发，点号不会被编码） */
    private static String disposition(ResponseEntity<byte[]> resp) {
        return String.valueOf(resp.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
    }

    private static String cell(byte[] xlsx, int row, int col) throws IOException {
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
            return new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(row).getCell(col));
        }
    }

    @Test
    void studentsDefaultToExcelWhenFormatOmitted() throws IOException {
        insertStudent("默认导出学员", 8, null);

        ResponseEntity<byte[]> resp = get(adminHeaders(), "/api/v1/export/students");

        assertTrue(contentType(resp).startsWith(XLSX_TYPE), "缺省 format 应导出 Excel：" + contentType(resp));
        assertTrue(disposition(resp).endsWith(".xlsx"), "文件名后缀应为 .xlsx：" + disposition(resp));
        assertEquals("姓名", cell(resp.getBody(), 0, 1), "导出内容应是可读的工作簿（表头）");
        assertEquals("默认导出学员", cell(resp.getBody(), 1, 1), "导出内容应是可读的工作簿（数据行）");
    }

    @Test
    void explicitFormatSelectsBetweenExcelAndCsv() throws IOException {
        Long studentId = insertStudent("格式学员", 8, null).getId();
        ConsumptionRecord r = new ConsumptionRecord();
        r.setStudentId(studentId);
        r.setBeforeCount(BigDecimal.valueOf(8));
        r.setAfterCount(BigDecimal.valueOf(7));
        r.setLessonType("1小时/次");
        r.setProject("跆拳道");
        r.setSource("BATCH");
        consumptionMapper.insert(r);

        // 账号只在 adminHeaders() 里种一次：同一用例内再次调用会撞用户名唯一键
        HttpHeaders headers = adminHeaders();
        ResponseEntity<byte[]> xlsx = get(headers, "/api/v1/export/students?format=xlsx");
        assertTrue(contentType(xlsx).startsWith(XLSX_TYPE), "format=xlsx 应导出 Excel");
        assertTrue(disposition(xlsx).endsWith(".xlsx"));

        ResponseEntity<byte[]> csv = get(headers, "/api/v1/export/students?format=csv");
        assertTrue(contentType(csv).startsWith("text/csv"), "format=csv 应导出 CSV");
        assertTrue(disposition(csv).endsWith(".csv"));
        assertEquals(0xEF, csv.getBody()[0] & 0xFF, "CSV 仍带 UTF-8 BOM");

        ResponseEntity<byte[]> records = get(headers, "/api/v1/export/records");
        assertTrue(contentType(records).startsWith(XLSX_TYPE), "消课记录缺省 format 应导出 Excel");
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(records.getBody()))) {
            assertEquals("消课记录", wb.getSheetName(0));
            assertEquals("学员姓名", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(0).getCell(1)));
            assertEquals("格式学员", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(1).getCell(1)));
            // v1.2.0 在「消课后课时」后新增「消课数」列，来源列顺移到第 11 列（下标 10）
            assertEquals("消课数", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(0).getCell(5)));
            assertEquals("1", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(1).getCell(5)),
                    "存量记录（直插未带 lesson_count）按列默认值 1 导出");
            assertEquals("批量消课", new DataFormatter().formatCellValue(wb.getSheetAt(0).getRow(1).getCell(10)),
                    "来源列应译为中文");
        }
    }
}
