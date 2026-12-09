package com.gym.lesson.service;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.enums.ReadDefaultReturnEnum;
import com.alibaba.excel.event.AnalysisEventListener;
import com.alibaba.excel.metadata.data.ReadCellData;
import com.alibaba.excel.util.DateUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.StudentUpsertDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.DictItem;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.CoachMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.DictItemVO;
import com.gym.lesson.vo.StudentImportResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 学员批量导入（v1.4.0，PRD 4.3 / 附录 A FR-03 扩展）：按标准模板 xlsx 一键导入学员档案。
 *
 * 模板列 = 系统录入学员所需的全部类目。导入规则：
 * 1) 整份文件原子——先逐行校验（复用学员表单同一个校验方法），任意一行有错则一行都不导入，
 *    返回错误清单让馆方改完重传，避免导入一半留下残缺数据；
 * 2) 与系统里在册学员「姓名 + 家长联系方式」都相同的行自动跳过（同一份文件重复上传不会建出重复学员）；
 * 3) 每名导入的学员走与手工新增完全相同的路径：自动开通学员端账号（账号=姓名，初始密码 123）、写操作日志。
 *
 * 读表用 EasyExcel 的原始单元格（READ_CELL_DATA）：日期单元格按 Excel 序列号换算，
 * 不依赖单元格显示格式；手机号等长数字列按 BigDecimal 取 plain 字符串，不会变成科学计数法。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudentImportService {

    /** 单次导入上限：馆方学员规模数百人，留足余量 */
    public static final int MAX_ROWS = 1000;

    /** 模板表头 = 系统录入学员所需的全部类目；顺序即模板列顺序（public：测试生成导入文件时复用） */
    public static final List<String> HEADERS = List.of(
            "姓名", "家长联系方式", "学习项目", "卡类型", "课时数量", "报名价格（元）",
            "到期时间", "课时类型", "所属教练", "备注");

    /** 「所属教练」多名之间的分隔符 */
    private static final String COACH_SPLIT = "[、,，/|;；]";

    /** 文本日期：2027-06-30 / 2027/6/30 / 2027.6.30 / 2027年6月30日（后面带不带时间都行） */
    private static final Pattern TEXT_DATE = Pattern.compile("(\\d{4})[-/.年]\\s*(\\d{1,2})[-/.月]\\s*(\\d{1,2})");
    /** 纯数字的 8 位日期：20270630 */
    private static final Pattern DIGIT_DATE = Pattern.compile("^(\\d{4})(\\d{2})(\\d{2})$");
    /** Excel 日期序列号的起点：序列 1 = 1900-01-01（Excel 把 1900 年误当闰年，多出的 2 月 29 日占 1，所以偏移取 1899-12-30） */
    private static final LocalDate EXCEL_EPOCH = LocalDate.of(1899, 12, 30);

    private final StudentService studentService;
    private final DictService dictService;
    private final StudentMapper studentMapper;
    private final CoachMapper coachMapper;
    private final OperationLogService logService;
    private final ExportService exportService;

    // ==================== 模板 ====================

    /** 空白的标准模板：「学员」工作表只有表头；填写规则、示例与当前可选值放在「填写说明」工作表 */
    public ExportService.FileVO template() {
        List<List<String>> notes = new ArrayList<>();
        notes.add(List.of("填写说明", "「学员」工作表第 1 行是表头，请不要改动；从第 2 行开始逐行填写，带 * 的为必填"));
        notes.add(List.of("姓名 *", "学员姓名，同时作为学员端登录账号（重名自动加序号），初始密码 123，最多 " + 48 + " 个字"));
        notes.add(List.of("家长联系方式 *", "手机号或座机"));
        notes.add(List.of("学习项目 *", "只能填以下之一：" + dictLabels(DictItem.TYPE_PROJECT)));
        notes.add(List.of("卡类型 *", "课时卡 或 不限次卡（半年卡）"));
        notes.add(List.of("课时数量", "课时卡必填（不小于 0 的整数）；不限次卡不用填"));
        notes.add(List.of("报名价格（元）*", "数字，例如 2000"));
        notes.add(List.of("到期时间 *", "日期，例如 2027-06-30；Excel 日期格式或文本都可以"));
        notes.add(List.of("课时类型 *", "只能填以下之一：" + dictLabels(DictItem.TYPE_LESSON_TYPE)));
        notes.add(List.of("所属教练 *", "在职教练的姓名或登录手机号；多名教练用「、」分隔。当前在职教练：" + coachOptions()));
        notes.add(List.of("备注", "选填"));
        notes.add(List.of("示例", "张伟 ｜ 13800000000 ｜ " + dictService.list(DictItem.TYPE_PROJECT).stream()
                .map(DictItemVO::getLabel).findFirst().orElse("跆拳道")
                + " ｜ 课时卡 ｜ 20 ｜ 2000 ｜ 2027-06-30 ｜ " + dictService.list(DictItem.TYPE_LESSON_TYPE).stream()
                .map(DictItemVO::getLabel).findFirst().orElse("1小时/次")
                + " ｜ " + coachOptions().split("、")[0] + " ｜ （备注可不填）"));
        notes.add(List.of("导入规则", "① 任意一行有错误，整份文件都不会导入，改正后重新上传；② 与系统里已有学员「姓名 + 家长联系方式」都相同的行自动跳过，不算错误；③ 导入的学员自动开通学员端账号（账号=姓名，初始密码 123）；④ 单次最多 " + MAX_ROWS + " 行。"));

        byte[] bytes = exportService.buildWorkbook(
                List.of("学员", "填写说明"),
                List.of(HEADERS.stream().map(List::of).toList(), List.of(List.of("项目"), List.of("说明"))),
                List.of(List.of(), notes));
        return new ExportService.FileVO("学员导入模板.xlsx", exportService.xlsxType(), bytes);
    }

    private String dictLabels(String dictType) {
        return dictService.list(dictType).stream().map(DictItemVO::getLabel).collect(Collectors.joining("、"));
    }

    /** 当前在职、未删除的教练：姓名（登录手机号） */
    private String coachOptions() {
        String options = coachMapper.selectList(new LambdaQueryWrapper<Coach>()
                        .eq(Coach::getStatus, 1).eq(Coach::getIsDeleted, 0).orderByAsc(Coach::getId))
                .stream().map(c -> c.getName() + "（" + c.getPhone() + "）")
                .collect(Collectors.joining("、"));
        return options.isEmpty() ? "（暂无在职教练，请先在「教练管理」新建）" : options;
    }

    // ==================== 导入 ====================

    @Transactional(rollbackFor = Exception.class)
    public StudentImportResultVO importStudents(LoginUser op, InputStream in) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可导入学员");
        }
        List<RawRow> rows = parse(in);
        if (rows.size() > MAX_ROWS) {
            throw BusinessException.bad("单次最多导入 " + MAX_ROWS + " 行，请拆分后重新上传");
        }

        StudentImportResultVO result = new StudentImportResultVO();
        result.setTotal(rows.size());
        Map<String, Long> coachIndex = coachIndex();

        // 第一遍：逐行校验，不落库。校验与手工新增是同一个方法，口径不会两边不一样
        List<ParsedRow> parsed = new ArrayList<>(rows.size());
        Set<String> seenInFile = new HashSet<>();
        for (RawRow raw : rows) {
            ParsedRow row = new ParsedRow(raw.rowNo(), text(raw, "姓名"));
            try {
                row.dto = toDto(raw, coachIndex);
                row.coachIds = studentService.validateUpsert(op, row.dto, null);
                String key = row.dto.getName() + "|" + row.dto.getParentPhone();
                if (!seenInFile.add(key)) {
                    throw BusinessException.bad("文件里有重复的学员（姓名 + 家长联系方式相同）");
                }
                if (studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                        .eq(Student::getName, row.dto.getName())
                        .eq(Student::getParentPhone, row.dto.getParentPhone())
                        .eq(Student::getIsArchived, 0)) > 0) {
                    row.skipReason = "系统里已有同名同联系方式的学员";
                }
            } catch (BusinessException e) {
                row.error = e.getMessage();
            }
            parsed.add(row);
        }

        for (ParsedRow row : parsed) {
            if (row.error != null) {
                result.getErrors().add(new StudentImportResultVO.RowIssue(row.rowNo, row.name, row.error));
            }
        }
        // 任意一行有错：整份文件都不导入，把错误清单交给前端展示
        if (!result.getErrors().isEmpty()) {
            return result;
        }

        // 第二遍：落库（与校验同一事务，中途异常整份回滚）
        for (ParsedRow row : parsed) {
            if (row.skipReason != null) {
                result.getSkipped().add(new StudentImportResultVO.RowIssue(row.rowNo, row.name, row.skipReason));
                continue;
            }
            try {
                studentService.create(op, row.dto);
            } catch (BusinessException e) {
                throw BusinessException.bad("第 " + row.rowNo + " 行（" + row.name + "）导入失败：" + e.getMessage()
                        + "。本次未导入任何学员，请修正后重新上传");
            }
            row.imported = true;
            result.setImported(result.getImported() + 1);
        }

        logService.record(op, "STUDENT_IMPORT", result.getImported() + " 名学员",
                "批量导入学员 " + result.getImported() + " 名（文件共 " + rows.size() + " 行，跳过 "
                        + result.getSkipped().size() + " 行）");
        return result;
    }

    /** 在职教练的检索索引：姓名、登录手机号都能查到（手机号按纯数字比对，兼容 Excel 把它存成数字） */
    private Map<String, Long> coachIndex() {
        Map<String, Long> index = new HashMap<>();
        for (Coach c : coachMapper.selectList(new LambdaQueryWrapper<Coach>()
                .eq(Coach::getStatus, 1).eq(Coach::getIsDeleted, 0).orderByAsc(Coach::getId))) {
            index.putIfAbsent(c.getName().trim(), c.getId());
            if (c.getPhone() != null) {
                index.putIfAbsent(c.getPhone().trim(), c.getId());
            }
        }
        return index;
    }

    /** 把一行原始单元格转成学员入参。格式问题在这里报错；业务规则（必填、字典、教练在职）交给 validateUpsert */
    private StudentUpsertDTO toDto(RawRow raw, Map<String, Long> coachIndex) {
        StudentUpsertDTO dto = new StudentUpsertDTO();
        dto.setName(text(raw, "姓名"));
        dto.setParentPhone(text(raw, "家长联系方式"));
        dto.setProject(text(raw, "学习项目"));
        dto.setUnlimited(parseCardType(text(raw, "卡类型")));

        String lessons = text(raw, "课时数量");
        dto.setLessonCount(lessons.isEmpty() ? null : parseInteger(lessons, "课时数量"));
        String price = text(raw, "报名价格（元）");
        dto.setRegistrationPrice(price.isEmpty() ? null : parseDecimal(price, "报名价格（元）"));
        String expireText = text(raw, "到期时间");
        dto.setExpireDate(expireText.isEmpty() ? null : parseDate(rawCell(raw, "到期时间"), "到期时间"));
        dto.setLessonType(text(raw, "课时类型"));
        dto.setRemark(text(raw, "备注"));

        String coaches = text(raw, "所属教练");
        if (!coaches.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (String token : coaches.split(COACH_SPLIT)) {
                String key = token.trim();
                if (key.isEmpty()) {
                    continue;
                }
                Long id = coachIndex.get(key);
                if (id == null) {
                    throw BusinessException.bad("所属教练「" + key + "」不存在或已停用（请填在职教练的姓名或登录手机号）");
                }
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
            dto.setCoachIds(ids);
        }
        return dto;
    }

    // ==================== 文件读取 ====================

    /** 读出来的一行：Excel 行号（表头是第 1 行）+ 按列号对齐的原始单元格（空单元格为 null） */
    private record RawRow(int rowNo, Map<String, Integer> columns, List<ReadCellData<?>> cells) {
    }

    /** 校验通过、等待落库的一行 */
    private static final class ParsedRow {
        final int rowNo;
        final String name;
        StudentUpsertDTO dto;
        List<Long> coachIds;
        String error;
        String skipReason;
        boolean imported;

        ParsedRow(int rowNo, String name) {
            this.rowNo = rowNo;
            this.name = name;
        }
    }

    /**
     * 读第一个工作表：第 1 行按表头名定位各列（列顺序可调整、多余列忽略），其余为数据行。
     * headRowNumber(0)：不让 EasyExcel 把第 1 行当表头吞掉，表头也走 invoke，由这里自己认。
     */
    private List<RawRow> parse(InputStream in) {
        List<Map<Integer, ReadCellData<?>>> raw = new ArrayList<>();
        try (com.alibaba.excel.ExcelReader reader = EasyExcel.read(in, new AnalysisEventListener<Map<Integer, ReadCellData<?>>>() {
                    @Override
                    public void invoke(Map<Integer, ReadCellData<?>> data, AnalysisContext context) {
                        raw.add(new LinkedHashMap<>(data));
                    }

                    @Override
                    public void doAfterAllAnalysed(AnalysisContext context) {
                    }
                })
                .readDefaultReturn(ReadDefaultReturnEnum.READ_CELL_DATA)
                .headRowNumber(0)
                .ignoreEmptyRow(true)
                .autoCloseStream(false)
                .build()) {
            reader.read(EasyExcel.readSheet(0).headRowNumber(0).build());
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.warn("读取学员导入文件失败", e);
            throw BusinessException.bad("无法读取该文件，请使用系统提供的 Excel 模板（.xlsx）填写");
        }
        if (raw.isEmpty()) {
            throw BusinessException.bad("文件里没有内容，请下载空白模板后填写");
        }

        Map<String, Integer> columns = new HashMap<>();
        Map<Integer, ReadCellData<?>> head = raw.get(0);
        head.forEach((idx, cell) -> {
            String title = cellText(cell);
            if (HEADERS.contains(title)) {
                columns.putIfAbsent(title, idx);
            }
        });
        List<String> missing = HEADERS.stream().filter(h -> !columns.containsKey(h)).toList();
        if (!missing.isEmpty()) {
            throw BusinessException.bad("模板格式不正确，缺少列：" + String.join("、", missing)
                    + "。请下载空白模板后按表头填写");
        }

        List<RawRow> rows = new ArrayList<>();
        for (int i = 1; i < raw.size(); i++) {
            Map<Integer, ReadCellData<?>> data = raw.get(i);
            int size = data.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1;
            List<ReadCellData<?>> cells = new ArrayList<>(Collections.nCopies(size, null));
            data.forEach((idx, cell) -> cells.set(idx, cell));
            rows.add(new RawRow(i + 1, columns, cells));
        }
        return rows;
    }

    // ==================== 单元格取值与解析 ====================

    private static ReadCellData<?> rawCell(RawRow row, String header) {
        Integer idx = row.columns().get(header);
        if (idx == null || idx >= row.cells().size()) {
            return null;
        }
        return row.cells().get(idx);
    }

    /** 单元格的文本：文本原样去空格；数字按 plain 字符串（手机号、价格不会变成科学计数法）；空单元格为空串 */
    private static String text(RawRow row, String header) {
        return cellText(rawCell(row, header));
    }

    private static String cellText(ReadCellData<?> cell) {
        if (cell == null || (isBlank(cell.getStringValue()) && cell.getNumberValue() == null
                && cell.getBooleanValue() == null)) {
            return "";
        }
        if (cell.getNumberValue() != null) {
            return cell.getNumberValue().stripTrailingZeros().toPlainString();
        }
        if (cell.getBooleanValue() != null) {
            return String.valueOf(cell.getBooleanValue());
        }
        return cell.getStringValue().trim();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /** Excel 日期序列号 → 日期（1900 日期系统） */
    private static LocalDate fromSerial(BigDecimal serial) {
        return EXCEL_EPOCH.plusDays(serial.longValue());
    }

    /** 单元格是否用了日期格式（日期列用它区分「2027-06-30」和普通数字） */
    private static boolean isDateFormatted(ReadCellData<?> cell) {
        return cell.getDataFormatData() != null
                && DateUtils.isADateFormat(cell.getDataFormatData().getIndex(), cell.getDataFormatData().getFormat());
    }

    private static Boolean parseCardType(String text) {
        if (text.isEmpty()) {
            throw BusinessException.bad("请填写卡类型（课时卡 / 不限次卡）");
        }
        if (text.contains("不限次") || text.contains("半年")) {
            return Boolean.TRUE;
        }
        if (text.equals("课时卡") || text.equals("限次") || text.equals("课时")) {
            return Boolean.FALSE;
        }
        throw BusinessException.bad("卡类型「" + text + "」无法识别，请填「课时卡」或「不限次卡」");
    }

    private static int parseInteger(String text, String column) {
        try {
            BigDecimal bd = new BigDecimal(text);
            if (bd.stripTrailingZeros().scale() > 0) {
                throw new NumberFormatException();
            }
            return bd.intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            throw BusinessException.bad(column + "「" + text + "」须为整数");
        }
    }

    private static BigDecimal parseDecimal(String text, String column) {
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw BusinessException.bad(column + "「" + text + "」须为数字");
        }
    }

    /** 日期列：Excel 日期单元格按序列号换算；文本支持 2027-06-30、2027/6/30、2027.6.30、2027年6月30日、20270630 */
    private static LocalDate parseDate(ReadCellData<?> cell, String column) {
        if (cell.getNumberValue() != null) {
            BigDecimal n = cell.getNumberValue();
            // 没设日期格式的纯数字：8 位数按 20270630 认，其余按 Excel 序列号认
            if (isDateFormatted(cell) || n.longValue() < 10000000L) {
                if (n.longValue() >= 1) {
                    return fromSerial(n);
                }
            } else {
                return parseTextDate(n.toPlainString(), column);
            }
            throw BusinessException.bad(column + "「" + n.toPlainString() + "」不是有效日期");
        }
        return parseTextDate(cellText(cell), column);
    }

    private static LocalDate parseTextDate(String text, String column) {
        if (!isBlank(text)) {
            Matcher m = TEXT_DATE.matcher(text);
            if (m.find()) {
                return toDate(m.group(1), m.group(2), m.group(3), text, column);
            }
            m = DIGIT_DATE.matcher(text.trim());
            if (m.matches()) {
                return toDate(m.group(1), m.group(2), m.group(3), text, column);
            }
        }
        throw BusinessException.bad(column + "「" + text + "」无法识别，请填 2027-06-30 这样的日期");
    }

    private static LocalDate toDate(String y, String m, String d, String raw, String column) {
        try {
            return LocalDate.of(Integer.parseInt(y), Integer.parseInt(m), Integer.parseInt(d));
        } catch (DateTimeException | NumberFormatException e) {
            throw BusinessException.bad(column + "「" + raw + "」不是有效日期");
        }
    }
}
