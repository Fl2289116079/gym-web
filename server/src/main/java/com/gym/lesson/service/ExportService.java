package com.gym.lesson.service;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.CsvUtil;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.vo.ConsumptionVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 数据导出（PRD FR-11，继承单机版三项导出）：
 * 学员名单 CSV/Excel、消课记录 CSV/Excel、综合报表 Excel（双 Sheet）。
 * CSV 带 UTF-8 BOM，Excel 直接打开不乱码；文件名规则与单机版一致。
 */
@Service
@RequiredArgsConstructor
public class ExportService {

    private static final DateTimeFormatter DTF = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final StudentService studentService;
    private final ConsumptionService consumptionService;
    private final CoachMapper coachMapper;

    /** 批量取教练姓名映射 */
    private Map<Long, String> coachNameMap(List<Student> students) {
        List<Long> ids = students.stream()
                .map(Student::getCoachId).filter(Objects::nonNull).distinct().toList();
        // 不能返回 Map.of()：不可变 Map 查 null 键会抛 NPE，而未分配教练的学员正是用 null 来查
        if (ids.isEmpty()) return Collections.emptyMap();
        return coachMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(c -> c.getId(), c -> c.getName(), (a, b) -> a));
    }

    /** 导出产物 */
    public record FileVO(String filename, String contentType, byte[] bytes) {
    }

    // ==================== 学员名单 ====================

    public FileVO exportStudents(String format, StudentQueryDTO q, LoginUser op) {
        List<Student> students = studentService.listForExport(q, op);
        if (students.isEmpty()) {
            throw BusinessException.bad("没有学员可导出");
        }
        Map<Long, String> coachNames = coachNameMap(students);
        Map<Long, String> accountNames = studentService.accountNames(students);

        List<String> headers = studentHeaders();
        List<List<String>> rows = new ArrayList<>();
        for (Student s : students) {
            rows.add(studentRow(s, coachNames.get(s.getCoachId()), accountNames.get(s.getId())));
        }
        String date = LocalDate.now().toString();
        if ("xlsx".equalsIgnoreCase(format)) {
            List<List<String>> head = headers.stream().map(List::of).toList();
            byte[] bytes = excelBytes(List.of("学员名单"), List.of(head), List.of(rows));
            return new FileVO("学员名单_" + date + ".xlsx", xlsxType(), bytes);
        }
        return new FileVO("学员名单_" + date + ".csv", csvType(),
                CsvUtil.toCsvBytes(headers, rows));
    }

    /**
     * 月度学员数据本地备份文件（v1.3.0）：仅备份全部在册学员数据（含积分与卡类型），
     * 即使当前 0 名学员也能生成含表头的有效 Excel，避免空馆无法确认备份。
     */
    public FileVO exportStudentsForBackup(LoginUser op) {
        List<Student> students = studentService.listForExport(new StudentQueryDTO(), op);
        Map<Long, String> coachNames = coachNameMap(students);
        Map<Long, String> accountNames = studentService.accountNames(students);

        List<String> headers = List.of("ID", "姓名", "家长联系方式", "学习项目", "卡类型",
                "剩余课时", "积分", "到期时间", "课时类型", "报名价格", "所属教练",
                "账号状态", "备注", "创建时间", "更新时间");
        List<List<String>> rows = new ArrayList<>(students.size());
        for (Student s : students) {
            rows.add(List.of(
                    String.valueOf(s.getId()),
                    s.getName(),
                    s.getParentPhone() == null ? "" : s.getParentPhone(),
                    s.getProject() == null ? "" : s.getProject(),
                    s.hasUnlimitedCard() ? "不限次卡" : "课时卡",
                    s.hasUnlimitedCard() ? "不限次" : String.valueOf(s.getLessonCount() == null ? 0 : s.getLessonCount()),
                    String.valueOf(s.getPointCount() == null ? 0 : s.getPointCount()),
                    s.getExpireDate() == null ? "" : s.getExpireDate().toString(),
                    s.getLessonType() == null ? "" : s.getLessonType(),
                    s.getRegistrationPrice() == null ? "0.00" : s.getRegistrationPrice().toPlainString(),
                    coachNames.get(s.getCoachId()) == null ? "未分配" : coachNames.get(s.getCoachId()),
                    accountNames.get(s.getId()) == null ? "未开通" : "已开通（" + accountNames.get(s.getId()) + "）",
                    s.getRemark() == null ? "" : s.getRemark(),
                    s.getCreatedAt() == null ? "" : DTF.format(s.getCreatedAt()),
                    s.getUpdatedAt() == null ? "" : DTF.format(s.getUpdatedAt())));
        }
        LocalDate today = LocalDate.now();
        String month = today.toString().substring(0, 7);
        List<List<String>> head = headers.stream().map(List::of).toList();
        byte[] bytes = excelBytes(List.of("学员数据备份"), List.of(head), List.of(rows));
        return new FileVO("学员数据备份_" + month + "_" + today + ".xlsx", xlsxType(), bytes);
    }

    // ==================== 消课记录 ====================

    public FileVO exportRecords(String format, RecordQueryDTO q, LoginUser op) {
        List<ConsumptionVO> records = consumptionService.listForExport(q, op);
        if (records.isEmpty()) {
            throw BusinessException.bad("没有可导出的记录");
        }
        List<String> headers = recordHeaders();
        List<List<String>> rows = new ArrayList<>();
        for (ConsumptionVO r : records) {
            rows.add(recordRow(r));
        }
        String start = q.getStart() == null ? "" : q.getStart().toString();
        String end = q.getEnd() == null ? LocalDate.now().toString() : q.getEnd().toString();
        if ("xlsx".equalsIgnoreCase(format)) {
            List<List<String>> head = headers.stream().map(List::of).toList();
            byte[] bytes = excelBytes(List.of("消课记录"), List.of(head), List.of(rows));
            return new FileVO("消课记录_" + start + "_" + end + ".xlsx", xlsxType(), bytes);
        }
        return new FileVO("消课记录_" + start + "_" + end + ".csv", csvType(),
                CsvUtil.toCsvBytes(headers, rows));
    }

    // ==================== 综合报表（双 Sheet，默认最近 1 年，沿用单机版） ====================

    public FileVO exportReport(LoginUser op) {
        StudentQueryDTO sq = new StudentQueryDTO();
        List<Student> students = studentService.listForExport(sq, op);

        RecordQueryDTO rq = new RecordQueryDTO();
        rq.setStart(LocalDate.now().minusYears(1));
        rq.setEnd(LocalDate.now());
        List<ConsumptionVO> records = consumptionService.listForExport(rq, op);

        if (students.isEmpty() && records.isEmpty()) {
            throw BusinessException.bad("没有数据可导出");
        }
        Map<Long, String> coachNames = coachNameMap(students);
        Map<Long, String> accountNames = studentService.accountNames(students);

        List<List<String>> studentHead = studentHeaders().stream().map(List::of).toList();
        List<List<String>> recordHead = recordHeaders().stream().map(List::of).toList();
        List<List<String>> studentRows = students.stream()
                .map(s -> studentRow(s, coachNames.get(s.getCoachId()), accountNames.get(s.getId())))
                .collect(Collectors.toList());
        List<List<String>> recordRows = records.stream().map(this::recordRow).collect(Collectors.toList());

        byte[] bytes = excelBytes(List.of("学员名单", "消课记录"),
                List.of(studentHead, recordHead), List.of(studentRows, recordRows));
        return new FileVO("综合报表_" + LocalDate.now() + ".xlsx", xlsxType(), bytes);
    }

    // ==================== 表头与行组装（中文表头与单机版对齐） ====================

    /** 学员名单表头与单机版对齐，仅去掉已下线的「出生年月」列（PRD V1.2 / 4.3 注） */
    private List<String> studentHeaders() {
        return List.of("ID", "姓名", "家长联系方式", "学习项目",
                "剩余课时", "到期时间", "课时类型", "报名价格", "所属教练",
                "账号状态", "备注", "创建时间", "更新时间");
    }

    private List<String> studentRow(Student s, String coachName, String accountName) {
        return List.of(
                String.valueOf(s.getId()),
                s.getName(),
                s.getParentPhone() == null ? "" : s.getParentPhone(),
                s.getProject() == null ? "" : s.getProject(),
                // 不限次卡没有课时余额，课时处只看到期时间（PRD 4.3）
                s.hasUnlimitedCard() ? "不限次" : String.valueOf(s.getLessonCount() == null ? 0 : s.getLessonCount()),
                s.getExpireDate() == null ? "" : s.getExpireDate().toString(),
                s.getLessonType() == null ? "" : s.getLessonType(),
                s.getRegistrationPrice() == null ? "0.00" : s.getRegistrationPrice().toPlainString(),
                coachName == null ? "未分配" : coachName,
                accountName == null ? "未开通" : "已开通（" + accountName + "）",
                s.getRemark() == null ? "" : s.getRemark(),
                s.getCreatedAt() == null ? "" : DTF.format(s.getCreatedAt()),
                s.getUpdatedAt() == null ? "" : DTF.format(s.getUpdatedAt()));
    }

    private List<String> recordHeaders() {
        return List.of("ID", "学员姓名", "消课时间", "消课前课时", "消课后课时", "消课数",
                "课时类型", "学习项目", "任课教练", "操作人", "来源");
    }

    /** 不限次学员的记录只体现签到时间：课时相关三列留空，姓名加「（不限次）」后缀（PRD 4.7.1） */
    private List<String> recordRow(ConsumptionVO r) {
        boolean unlimited = Boolean.TRUE.equals(r.getUnlimited());
        return List.of(
                String.valueOf(r.getId()),
                (r.getStudentName() == null ? "" : r.getStudentName()) + (unlimited ? "（不限次）" : ""),
                r.getConsumeTime() == null ? "" : DTF.format(r.getConsumeTime()),
                unlimited ? "" : String.valueOf(r.getBeforeCount()),
                unlimited ? "" : String.valueOf(r.getAfterCount()),
                unlimited ? "" : String.valueOf(r.getLessonCount() == null ? 1 : r.getLessonCount()),
                r.getLessonType() == null ? "" : r.getLessonType(),
                r.getProject() == null ? "" : r.getProject(),
                r.getCoachName() == null ? "" : r.getCoachName(),
                r.getOperatorName() == null ? "" : r.getOperatorName(),
                sourceLabel(r.getSource()));
    }

    private String sourceLabel(String source) {
        if (source == null) return "";
        return switch (source) {
            case "BATCH" -> "批量消课";
            case "SCAN" -> "扫码签到";
            case "IMPORT" -> "历史导入";
            default -> source;
        };
    }

    // ==================== Excel / CSV 类型 ====================

    private byte[] excelBytes(List<String> sheetNames,
                              List<List<List<String>>> heads,
                              List<List<List<String>>> dataRows) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ExcelWriter writer = EasyExcel.write(bos).build()) {
            for (int i = 0; i < sheetNames.size(); i++) {
                WriteSheet sheet = EasyExcel.writerSheet(i, sheetNames.get(i))
                        .head(heads.get(i))
                        .registerWriteHandler(new LongestMatchColumnWidthStyleStrategy())
                        .build();
                writer.write(dataRows.get(i), sheet);
            }
        } catch (Exception e) {
            throw BusinessException.bad("生成 Excel 失败：" + e.getMessage());
        }
        return bos.toByteArray();
    }

    private String csvType() {
        return "text/csv;charset=UTF-8";
    }

    private String xlsxType() {
        return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    }
}
