package com.gym.lesson.service;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.ExcelWriter;
import com.alibaba.excel.write.metadata.WriteSheet;
import com.alibaba.excel.write.style.column.LongestMatchColumnWidthStyleStrategy;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.CsvUtil;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.dto.StudentQueryDTO;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.CourseScheduleMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.ConsumptionVO;
import com.gym.lesson.vo.ScheduleSlotVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private static final DateTimeFormatter DTM = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final StudentService studentService;
    private final ConsumptionService consumptionService;
    private final StudentMapper studentMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final CourseScheduleMapper scheduleMapper;
    private final StudentCoachService studentCoachService;

    /** 导出产物 */
    public record FileVO(String filename, String contentType, byte[] bytes) {
    }

    // ==================== 学员名单 ====================

    public FileVO exportStudents(String format, StudentQueryDTO q, LoginUser op) {
        List<Student> students = studentService.listForExport(q, op);
        if (students.isEmpty()) {
            throw BusinessException.bad("没有学员可导出");
        }
        // v1.4.0 起学员可归属多名教练：姓名顿号拼接；没有教练的写「未设置」（页面上标蓝色）
        Map<Long, String> coachNames = studentCoachService.coachNames(students);
        Map<Long, String> accountNames = studentService.accountNames(students);

        List<String> headers = studentHeaders();
        List<List<String>> rows = new ArrayList<>();
        for (Student s : students) {
            rows.add(studentRow(s, coachNames.get(s.getId()), accountNames.get(s.getId())));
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
        Map<Long, String> coachNames = studentCoachService.coachNames(students);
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
                    coachNames.get(s.getId()) == null ? NO_COACH : coachNames.get(s.getId()),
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

    // ==================== 消课记录明细导出（v1.4.0：消课记录页、学员详情） ====================

    /** 学员没有所属教练时导出里的写法（教练账号被删除后释放的学员，页面上标蓝色） */
    private static final String NO_COACH = "未设置";

    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    /** 表头：前 8 列按需求所列顺序（姓名、开课时间、消课时间、剩余课时、到期时间、总课时、截止时间、课程类型），其后为便于核对的补充列 */
    private static final List<String> CONSUMPTION_EXPORT_HEADERS = List.of(
            "姓名", "开课时间", "消课时间", "剩余课时", "到期时间", "总课时", "截止时间", "课程类型",
            "本次消课数", "卡类型", "课时类型", "所属教练", "任课教练", "操作人", "来源", "建档日期");

    /** 每一列的口径，写进导出文件的第二个 Sheet，免得看表的人猜「开课时间」「总课时」指什么 */
    private static final List<List<String>> CONSUMPTION_EXPORT_NOTES = List.of(
            List.of("姓名", "学员姓名；不限次卡学员带「（不限次）」"),
            List.of("开课时间", "该学员消课当天的排课开始时间；当天没有排课则为空。同一天排了多节课时，取开始时间最接近消课时间的那一节"),
            List.of("消课时间", "这次签到消课实际操作的时间"),
            List.of("剩余课时", "这次消课之后的课时余额；不限次卡显示「不限次」"),
            List.of("到期时间", "学员课时卡的有效期截止日"),
            List.of("总课时", "累计课时 = 历史已消课时 + 当前剩余课时（含课时调整的影响）；不限次卡显示「不限次」"),
            List.of("截止时间", "当天那节课的排课结束时间；当天没有排课或排课时未填结束时间则为空"),
            List.of("课程类型", "学习项目（跆拳道 / 跆拳道私教 / 空手道 / 空手道私教等）"),
            List.of("本次消课数", "这次签到扣了几节课；不限次卡为空"),
            List.of("卡类型", "课时卡 / 不限次卡（按学员当前档案）"),
            List.of("课时类型", "1小时/次、1.5小时/次等"),
            List.of("所属教练", "学员当前归属的教练，多名用「、」分隔；没有教练显示「未设置」"),
            List.of("任课教练", "发起这次消课的教练；由馆长/前台代为消课时为空"),
            List.of("操作人", "执行这次消课的登录账号姓名"),
            List.of("来源", "批量消课 / 扫码签到 / 历史导入"),
            List.of("建档日期", "学员档案的创建日期"));

    /**
     * 消课记录导出（v1.4.0 需求，xlsx）：跟随当前筛选条件——批量（检索结果）或单个学员的全部记录。
     *
     * 需求只列了列名，「开课时间 / 截止时间 / 总课时」在系统里没有同名字段，口径是代理的判断（待馆方确认，
     * 见 PROGRESS §5）：开课时间与截止时间取该学员消课当天那节课的排课起止时间；总课时 = 已消 + 当前剩余。
     * 另给「建档日期」「到期时间」等补充列，万一馆方指的是课时卡意义上的开课/截止，数据也在表里。
     */
    public FileVO exportConsumptions(RecordQueryDTO q, LoginUser op) {
        // 导出权限仅管理侧（PRD 4.10 规则 4）。Controller 已拦一道，这里再拦：服务方法也会被内部直接调用
        if (op == null || !RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可导出数据");
        }
        List<ConsumptionVO> records = consumptionService.listForExport(q, op);
        if (records.isEmpty()) {
            throw BusinessException.bad("没有可导出的记录");
        }
        List<Long> studentIds = records.stream().map(ConsumptionVO::getStudentId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Student> students = studentIds.isEmpty() ? Map.of()
                : studentMapper.selectBatchIds(studentIds).stream()
                        .collect(Collectors.toMap(Student::getId, s -> s, (a, b) -> a));

        // 总课时 = 历史已消 + 当前剩余：已消按学员汇总全部消课记录的本次消课数
        Map<Long, Integer> consumed = new HashMap<>();
        if (!studentIds.isEmpty()) {
            for (ConsumptionRecord r : consumptionMapper.selectList(new LambdaQueryWrapper<ConsumptionRecord>()
                    .select(ConsumptionRecord::getStudentId, ConsumptionRecord::getLessonCount)
                    .in(ConsumptionRecord::getStudentId, studentIds))) {
                consumed.merge(r.getStudentId(), r.getLessonCount() == null ? 1 : r.getLessonCount(), Integer::sum);
            }
        }
        Map<Long, String> ownerCoaches = students.isEmpty() ? Map.of()
                : studentCoachService.coachNames(students.values());

        // 开课/截止时间：只取记录所跨日期段内的排课，再按「学员 + 日期」归组
        LocalDate minDate = null;
        LocalDate maxDate = null;
        for (ConsumptionVO r : records) {
            if (r.getConsumeTime() != null) {
                LocalDate d = r.getConsumeTime().toLocalDate();
                minDate = minDate == null || d.isBefore(minDate) ? d : minDate;
                maxDate = maxDate == null || d.isAfter(maxDate) ? d : maxDate;
            }
        }
        Map<String, List<ScheduleSlotVO>> slots = new HashMap<>();
        if (minDate != null) {
            Set<Long> idSet = new HashSet<>(studentIds);
            for (ScheduleSlotVO slot : scheduleMapper.slotsBetween(minDate, maxDate)) {
                if (idSet.contains(slot.getStudentId())) {
                    slots.computeIfAbsent(slotKey(slot.getStudentId(), slot.getLessonDate()), k -> new ArrayList<>()).add(slot);
                }
            }
        }

        List<List<String>> rows = new ArrayList<>(records.size());
        for (ConsumptionVO r : records) {
            rows.add(consumptionExportRow(r, students.get(r.getStudentId()),
                    consumed.getOrDefault(r.getStudentId(), 0),
                    ownerCoaches.get(r.getStudentId()), nearestSlot(slots, r)));
        }

        String filename;
        if (students.size() == 1) {
            String only = students.values().iterator().next().getName();
            filename = "消课记录_" + only.replaceAll("[\\\\/:*?\"<>|]", "_") + "_全部.xlsx";
        } else {
            filename = "消课记录_" + minDate + "_" + maxDate + ".xlsx";
        }
        byte[] bytes = excelBytes(List.of("消课记录", "列说明"),
                List.of(CONSUMPTION_EXPORT_HEADERS.stream().map(List::of).toList(),
                        List.of(List.of("列名"), List.of("说明"))),
                List.of(rows, CONSUMPTION_EXPORT_NOTES));
        return new FileVO(filename, xlsxType(), bytes);
    }

    private List<String> consumptionExportRow(ConsumptionVO r, Student s, int consumedLessons,
                                              String ownerCoaches, ScheduleSlotVO slot) {
        boolean unlimited = s != null ? s.hasUnlimitedCard() : Boolean.TRUE.equals(r.getUnlimited());
        LocalDate consumeDate = r.getConsumeTime() == null ? null : r.getConsumeTime().toLocalDate();
        int remaining = s == null || s.getLessonCount() == null ? 0 : s.getLessonCount();
        return List.of(
                (r.getStudentName() == null ? "" : r.getStudentName()) + (unlimited ? "（不限次）" : ""),
                slotTime(consumeDate, slot == null ? null : slot.getStartTime()),
                r.getConsumeTime() == null ? "" : DTF.format(r.getConsumeTime()),
                // 剩余课时取这次消课之后的余额（记录上的快照）
                unlimited ? "不限次" : String.valueOf(r.getAfterCount() == null ? remaining : r.getAfterCount()),
                s == null || s.getExpireDate() == null ? "" : s.getExpireDate().toString(),
                unlimited ? "不限次" : String.valueOf(consumedLessons + remaining),
                slotTime(consumeDate, slot == null ? null : slot.getEndTime()),
                r.getProject() == null ? "" : r.getProject(),
                unlimited || r.getLessonCount() == null ? "" : String.valueOf(r.getLessonCount()),
                s == null ? "" : s.hasUnlimitedCard() ? "不限次卡" : "课时卡",
                r.getLessonType() == null ? "" : r.getLessonType(),
                ownerCoaches == null ? NO_COACH : ownerCoaches,
                r.getCoachName() == null ? "" : r.getCoachName(),
                r.getOperatorName() == null ? "" : r.getOperatorName(),
                sourceLabel(r.getSource()),
                s == null || s.getCreatedAt() == null ? "" : s.getCreatedAt().toLocalDate().toString());
    }

    private static String slotTime(LocalDate date, java.time.LocalTime time) {
        return date == null || time == null ? "" : date + " " + time.format(HM);
    }

    private static String slotKey(Long studentId, LocalDate date) {
        return studentId + "|" + date;
    }

    /** 当天排课里开始时间最接近这次消课时间的那一节（一天多节课时用来判断记录对应哪节课）；没有排课则为空 */
    private static ScheduleSlotVO nearestSlot(Map<String, List<ScheduleSlotVO>> slots, ConsumptionVO r) {
        if (r.getConsumeTime() == null || r.getStudentId() == null) {
            return null;
        }
        List<ScheduleSlotVO> list = slots.get(slotKey(r.getStudentId(), r.getConsumeTime().toLocalDate()));
        if (list == null || list.isEmpty()) {
            return null;
        }
        long minute = r.getConsumeTime().getHour() * 60L + r.getConsumeTime().getMinute();
        ScheduleSlotVO best = null;
        long bestGap = Long.MAX_VALUE;
        for (ScheduleSlotVO s : list) {
            if (s.getStartTime() == null) {
                continue;
            }
            long gap = Math.abs(s.getStartTime().getHour() * 60L + s.getStartTime().getMinute() - minute);
            if (gap < bestGap) {
                bestGap = gap;
                best = s;
            }
        }
        return best;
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
        Map<Long, String> coachNames = studentCoachService.coachNames(students);
        Map<Long, String> accountNames = studentService.accountNames(students);

        List<List<String>> studentHead = studentHeaders().stream().map(List::of).toList();
        List<List<String>> recordHead = recordHeaders().stream().map(List::of).toList();
        List<List<String>> studentRows = students.stream()
                .map(s -> studentRow(s, coachNames.get(s.getId()), accountNames.get(s.getId())))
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
                coachName == null ? NO_COACH : coachName,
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

    /**
     * 生成多 Sheet 的 Excel（v1.4.0 抽成公共方法：学员导入模板也要用，避免两边各写一份写出逻辑）。
     * heads / dataRows 的下标与 sheetNames 一一对应；每个表头是「列 → 多级标题」的列表。
     */
    public byte[] buildWorkbook(List<String> sheetNames,
                                List<List<List<String>>> heads,
                                List<List<List<String>>> dataRows) {
        return excelBytes(sheetNames, heads, dataRows);
    }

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

    /** xlsx 的 Content-Type（学员导入模板的下载接口也用它） */
    public String xlsxType() {
        return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    }
}
