package com.gym.lesson.service;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.enums.ReadDefaultReturnEnum;
import com.alibaba.excel.event.AnalysisEventListener;
import com.alibaba.excel.metadata.data.ReadCellData;
import com.alibaba.excel.util.DateUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.LessonHours;
import com.gym.lesson.entity.GymBranch;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.GymBranchMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.BranchScope;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.StudentImportResultVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 学员批量导入（v1.6.0 重定义，PRD 4.3）：模板 = 旧单机版导出的学员表格式，迁移历史学员用。
 *
 * 模板 10 列：学员姓名 / 手机号码 / 学员卡号 / 所属教练 / 学员性别 / 生日 / 到期时间 / 剩余课时 / 备注 / 报名时间。
 * 除「学员姓名 + 手机号码」外全部选填——历史数据里到期时间、剩余课时、生日等本来就常常是空的，
 * 学习项目/课时类型/卡类型旧表里没有，导入的新学员这些字段留空，等续费或编辑档案时再补。
 *
 * 导入规则：
 * 1) 整份文件原子——先逐行校验，任意一行有错则一行都不导入，返回错误清单让馆方改完重传；
 * 2) 与本馆已有学员「学员姓名 + 手机号码」都相同的行按「覆盖更新」处理：只更新文件里填了的字段，
 *    文件里空着的字段不动系统原值（重复导入不会清掉续费/消课产生的数据），学员账号、积分、教练都保留；
 * 3) 「所属教练」列暂不自动关联（列保留在模板里，导入后请在学员档案里手动选择教练）；
 * 4) 「报名时间」写入学员的报名时间（学员列表/档案里展示），不填按导入时间；
 * 5) 新学员走与手工新增相同的落库路径：自动开通学员端账号（账号=姓名，初始密码 123）、写操作日志。
 *
 * 读表用 EasyExcel 的原始单元格（READ_CELL_DATA）：日期按 Excel 序列号换算，不依赖单元格显示格式；
 * 手机号/卡号等长数字列按 BigDecimal 取 plain 字符串，不会变成科学计数法。
 * 表头行不固定在第 1 行：旧系统导出的文件常常前面还有标题行，这里在前 10 行里自动找表头。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StudentImportService {

    /** 单次导入上限：馆方学员规模数百人，留足余量 */
    public static final int MAX_ROWS = 1000;

    /** 模板表头 = 旧单机版学员表的全部列；顺序即模板列顺序（public：测试生成导入文件时复用） */
    public static final List<String> HEADERS = List.of(
            "学员姓名", "手机号码", "学员卡号", "所属教练", "学员性别", "生日",
            "到期时间", "剩余课时", "备注", "报名时间");

    /** 表头识别时要求命中的最少列数（防止把数据行误认成表头） */
    private static final int HEADER_MIN_MATCH = 3;
    /** 在前多少行里找表头（旧系统导出文件标题 + 空行一般不超过几行） */
    private static final int HEADER_SCAN_ROWS = 10;

    /** 文本日期：2016-06-13 / 2016/6/13 / 2016.6.13 / 2016年6月13日（后面可带时间） */
    private static final Pattern TEXT_DATE = Pattern.compile("(\\d{4})[-/.年]\\s*(\\d{1,2})[-/.月]\\s*(\\d{1,2})");
    /** 文本时间（日期后面可选的部分）：18:08 / 18:08:00（全角冒号兼容） */
    private static final Pattern TEXT_TIME = Pattern.compile("[ T时]\\s*(\\d{1,2})[:：](\\d{1,2})(?:[:：](\\d{1,2}))?");
    /** 纯数字的 8 位日期：20160613 */
    private static final Pattern DIGIT_DATE = Pattern.compile("^(\\d{4})(\\d{2})(\\d{2})$");
    /** Excel 日期序列号的起点：序列 1 = 1900-01-01（Excel 把 1900 年误当闰年，多出的 2 月 29 日占 1，所以偏移取 1899-12-30） */
    private static final LocalDate EXCEL_EPOCH = LocalDate.of(1899, 12, 30);

    private final StudentMapper studentMapper;
    private final GymBranchMapper branchMapper;
    private final SysUserService userService;
    private final OperationLogService logService;
    private final ExportService exportService;

    // ==================== 模板 ====================

    /** 空白的标准模板：「学员」工作表只有表头；填写规则与导入规则放在「填写说明」工作表 */
    public ExportService.FileVO template() {
        List<List<String>> notes = new ArrayList<>();
        notes.add(List.of("填写说明", "「学员」工作表第 1 行是表头，请不要改动；从第 2 行开始逐行填写，带 * 的为必填"));
        notes.add(List.of("学员姓名 *", "必填；同时作为学员端登录账号（重名自动加序号），初始密码 123，最多 48 个字"));
        notes.add(List.of("手机号码 *", "必填；家长联系方式，手机号或座机"));
        notes.add(List.of("学员卡号", "选填；旧系统的实体卡号，导入后显示在学员档案里"));
        notes.add(List.of("所属教练", "选填；当前版本导入不自动关联教练，导入后请在学员档案里手动选择所属教练"));
        notes.add(List.of("学员性别", "选填；只能填 男 或 女"));
        notes.add(List.of("生日", "选填；日期，如 2016-06-13，Excel 日期格式或文本都可以"));
        notes.add(List.of("到期时间", "选填；日期，如 2027-06-30；不填表示未设置到期时间（不参与到期预警）"));
        notes.add(List.of("剩余课时", "选填；不小于 0 的整数，不填按 0"));
        notes.add(List.of("备注", "选填"));
        notes.add(List.of("报名时间", "选填；日期或日期时间，如 2025-06-15 18:08；填了会作为学员的报名时间，不填按导入时间"));
        notes.add(List.of("示例", "鲍宸玺 ｜ 18957116148 ｜ 6008561160 ｜ 胡教练 ｜ 男 ｜ 2017-02-11 ｜ （到期可不填） ｜ 20 ｜ （备注可不填） ｜ 2025-06-15 18:08"));
        notes.add(List.of("导入规则", "① 任意一行有错误，整份文件都不会导入，改正后重新上传；"
                + "② 与本馆已有学员「学员姓名 + 手机号码」都相同的行按覆盖更新处理：只更新文件里填了的字段，空着的字段保留系统原值；"
                + "③ 新学员自动开通学员端账号（账号=姓名，初始密码 123）；"
                + "④ 所属教练列暂不自动关联，导入后手动选择；"
                + "⑤ 单次最多 " + MAX_ROWS + " 行。"));

        byte[] bytes = exportService.buildWorkbook(
                List.of("学员", "填写说明"),
                List.of(HEADERS.stream().map(List::of).toList(), List.of(List.of("项目"), List.of("说明"))),
                List.of(List.of(), notes));
        return new ExportService.FileVO("学员导入模板.xlsx", exportService.xlsxType(), bytes);
    }

    // ==================== 导入 ====================

    /**
     * @param branchId 目标分馆：分馆长导入固定本馆（传了别的分馆直接 403）；
     *                 超管必传（界面会选分馆），且分馆必须存在且启用
     */
    @Transactional(rollbackFor = Exception.class)
    public StudentImportResultVO importStudents(LoginUser op, Long branchId, InputStream in) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可导入学员");
        }
        long target = resolveBranch(op, branchId);

        List<RawRow> rows = parse(in);
        if (rows.size() > MAX_ROWS) {
            throw BusinessException.bad("单次最多导入 " + MAX_ROWS + " 行，请拆分后重新上传");
        }

        StudentImportResultVO result = new StudentImportResultVO();
        result.setTotal(rows.size());

        // 第一遍：逐行校验，不落库。与库里的重复不算错——按「覆盖更新」处理
        List<LenientRow> parsed = new ArrayList<>(rows.size());
        Set<String> seenInFile = new HashSet<>();
        for (RawRow raw : rows) {
            LenientRow row = new LenientRow(raw.rowNo(), raw.text(0));
            try {
                row.data = toStudent(raw);
                String key = row.data.getName() + "|" + row.data.getParentPhone();
                if (!seenInFile.add(key)) {
                    throw BusinessException.bad("文件里有重复的学员（学员姓名 + 手机号码相同）");
                }
            } catch (BusinessException e) {
                row.error = e.getMessage();
            }
            parsed.add(row);
        }

        for (LenientRow row : parsed) {
            if (row.error != null) {
                result.getErrors().add(new StudentImportResultVO.RowIssue(row.rowNo, row.name, row.error));
            }
        }
        // 任意一行有错：整份文件都不导入，把错误清单交给前端展示
        if (!result.getErrors().isEmpty()) {
            return result;
        }

        // 第二遍：落库（与校验同一事务，中途异常整份回滚）
        for (LenientRow row : parsed) {
            Student data = row.data;
            Student existing = studentMapper.selectList(new LambdaQueryWrapper<Student>()
                            .eq(Student::getBranchId, target)
                            .eq(Student::getName, data.getName())
                            .eq(Student::getParentPhone, data.getParentPhone())
                            .eq(Student::getIsArchived, 0)
                            .orderByAsc(Student::getId)
                            .last("LIMIT 1"))
                    .stream().findFirst().orElse(null);
            if (existing == null) {
                insertStudent(op, target, data);
                result.setImported(result.getImported() + 1);
            } else {
                overwriteStudent(existing, data);
                result.setUpdated(result.getUpdated() + 1);
                result.getUpdatedRows().add(new StudentImportResultVO.RowIssue(row.rowNo, row.name,
                        "已覆盖系统里已有的学员（只更新了文件里填了的字段）"));
            }
        }

        logService.record(op, "STUDENT_IMPORT",
                result.getImported() + " 名学员",
                "批量导入学员：新增 " + result.getImported() + " 名，覆盖更新 " + result.getUpdated()
                        + " 名（文件共 " + rows.size() + " 行）");
        return result;
    }

    /** 目标分馆：分馆长固定本馆；超管必须显式选一个存在且启用的分馆 */
    private long resolveBranch(LoginUser op, Long branchId) {
        if (RoleConst.SUPER_ADMIN.equals(op.getRole())) {
            if (branchId == null) {
                throw BusinessException.bad("请选择要导入的分馆");
            }
            GymBranch branch = branchMapper.selectById(branchId);
            if (branch == null || branch.getStatus() == null || branch.getStatus() != 1) {
                throw BusinessException.bad("分馆不存在或已停用，请重新选择");
            }
            return branchId;
        }
        Long own = BranchScope.get() != null ? BranchScope.get() : op.getBranchId();
        if (own == null) {
            throw BusinessException.bad("当前账号未绑定分馆，无法导入学员");
        }
        if (branchId != null && !branchId.equals(own)) {
            throw BusinessException.forbidden("分馆长只能导入本馆学员");
        }
        return own;
    }

    /** 新学员落库：与手工新增同路径——自动开通学员端账号（账号=姓名，初始密码 123） */
    private void insertStudent(LoginUser op, long branchId, Student data) {
        Student s = new Student();
        s.setBranchId(branchId);
        s.setName(data.getName());
        s.setParentPhone(data.getParentPhone());
        s.setCardNo(data.getCardNo());
        s.setGender(data.getGender());
        s.setBirthDate(data.getBirthDate());
        // 项目/课时类型旧表里没有，留空待续费或编辑档案时补；价格无来源按 0；教练暂不关联
        s.setProject(null);
        s.setLessonType(null);
        s.setRegistrationPrice(BigDecimal.ZERO);
        s.setLessonCount(data.getLessonCount() == null ? BigDecimal.ZERO : data.getLessonCount());
        s.setUnlimited(0);
        s.setExpireDate(data.getExpireDate());
        s.setCoachId(null);
        s.setRemark(data.getRemark());
        s.setPointCount(0);
        s.setIsArchived(0);
        if (data.getCreatedAt() != null) {
            s.setCreatedAt(data.getCreatedAt());
        }
        studentMapper.insert(s);
        // 账号开不出来（如姓名过长撞上限）时整条回滚，避免留下没有账号的学员
        userService.openStudentAccount(op, s.getId());
    }

    /**
     * 覆盖更新：只更新文件里填了的字段（updateById 只写非空列），
     * 系统里的积分、教练、项目、卡类型、价格、账号、报名时间都保留不动。
     * 一行只填了姓名+手机号时没有任何可覆盖字段，跳过 SQL（空 update 会直接报错）。
     */
    private void overwriteStudent(Student existing, Student data) {
        Student patch = new Student();
        patch.setId(existing.getId());
        if (data.getCardNo() != null) {
            patch.setCardNo(data.getCardNo());
        }
        if (data.getGender() != null) {
            patch.setGender(data.getGender());
        }
        if (data.getBirthDate() != null) {
            patch.setBirthDate(data.getBirthDate());
        }
        if (data.getExpireDate() != null) {
            patch.setExpireDate(data.getExpireDate());
        }
        if (data.getLessonCount() != null) {
            patch.setLessonCount(data.getLessonCount());
        }
        if (data.getRemark() != null && !data.getRemark().isBlank()) {
            patch.setRemark(data.getRemark());
        }
        if (patch.getCardNo() == null && patch.getGender() == null && patch.getBirthDate() == null
                && patch.getExpireDate() == null && patch.getLessonCount() == null && patch.getRemark() == null) {
            return;
        }
        studentMapper.updateById(patch);
    }

    // ==================== 行解析（选填口径） ====================

    /** 读出来的一行：Excel 行号（表头是第 1 行）+ 按列号对齐的原始单元格（空单元格为 null） */
    private record RawRow(int rowNo, Map<String, Integer> columns, List<ReadCellData<?>> cells) {

        /** 按模板列序号取单元格文本；越界（该行比表头短）为空串 */
        String text(int headerIndex) {
            Integer idx = columns.get(HEADERS.get(headerIndex));
            if (idx == null || idx >= cells.size()) {
                return "";
            }
            return cellText(cells.get(idx));
        }

        ReadCellData<?> cell(int headerIndex) {
            Integer idx = columns.get(HEADERS.get(headerIndex));
            if (idx == null || idx >= cells.size()) {
                return null;
            }
            return cells.get(idx);
        }
    }

    /** 校验通过、等待落库的一行 */
    private static final class LenientRow {
        final int rowNo;
        final String name;
        Student data;
        String error;

        LenientRow(int rowNo, String name) {
            this.rowNo = rowNo;
            this.name = name;
        }
    }

    /**
     * 一行原始单元格 → 待落库的学员数据。格式问题在这里报错；
     * 姓名/手机号必填，其余全部选填（空 = 不覆盖系统原值）。
     */
    private Student toStudent(RawRow raw) {
        Student s = new Student();
        String name = raw.text(0);
        if (name.isEmpty()) {
            throw BusinessException.bad("学员姓名不能为空");
        }
        if (name.length() > 48) {
            throw BusinessException.bad("学员姓名过长（最多 48 个字）");
        }
        s.setName(name);

        String phone = raw.text(1);
        if (phone.isEmpty()) {
            throw BusinessException.bad("手机号码不能为空");
        }
        if (phone.length() > 20) {
            throw BusinessException.bad("手机号码过长");
        }
        s.setParentPhone(phone);

        String cardNo = raw.text(2);
        if (cardNo.length() > 50) {
            throw BusinessException.bad("学员卡号过长（最多 50 个字符）");
        }
        s.setCardNo(cardNo.isEmpty() ? null : cardNo);

        // 「所属教练」（第 4 列）暂不自动关联：读到也不处理，说明见模板「填写说明」
        String gender = raw.text(4);
        if (!gender.isEmpty() && !"男".equals(gender) && !"女".equals(gender)) {
            throw BusinessException.bad("学员性别「" + gender + "」无法识别，请填 男 或 女");
        }
        s.setGender(gender.isEmpty() ? null : gender);

        String birth = raw.text(5);
        s.setBirthDate(birth.isEmpty() ? null : parseDate(raw.cell(5), "生日"));
        String expire = raw.text(6);
        s.setExpireDate(expire.isEmpty() ? null : parseDate(raw.cell(6), "到期时间"));

        String lessons = raw.text(7);
        if (!lessons.isEmpty()) {
            BigDecimal count = parseLessonCount(lessons);
            s.setLessonCount(count);
        }

        String remark = raw.text(8);
        if (remark.length() > 500) {
            throw BusinessException.bad("备注过长（最多 500 个字）");
        }
        s.setRemark(remark.isEmpty() ? null : remark);

        String register = raw.text(9);
        s.setCreatedAt(register.isEmpty() ? null : parseDateTime(raw.cell(9), "报名时间"));
        return s;
    }

    // ==================== 文件读取 ====================

    /**
     * 读第一个工作表：在前几行里自动找表头行（旧系统导出的文件常常第 1 行是大标题），
     * 表头按列名定位（列顺序可调整、多余列忽略），其余为数据行。
     * headRowNumber(0)：不让 EasyExcel 把第 1 行当表头吞掉，全部行都走 invoke，由这里自己认。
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

        // 找表头行：命中模板列名最多的前几行里取第一行（要求至少命中 3 列，防止把数据行当表头）
        int headIndex = -1;
        Map<String, Integer> columns = new LinkedHashMap<>();
        for (int i = 0; i < Math.min(HEADER_SCAN_ROWS, raw.size()); i++) {
            Map<String, Integer> candidate = new LinkedHashMap<>();
            raw.get(i).forEach((idx, cell) -> {
                String title = cellText(cell);
                if (HEADERS.contains(title) && !candidate.containsValue(idx)) {
                    candidate.putIfAbsent(title, idx);
                }
            });
            if (candidate.size() >= HEADER_MIN_MATCH) {
                headIndex = i;
                columns = candidate;
                break;
            }
        }
        if (headIndex < 0) {
            throw BusinessException.bad("模板格式不正确，前 " + HEADER_SCAN_ROWS + " 行里没有找到表头（"
                    + String.join("、", HEADERS) + "）。请下载空白模板后按表头填写");
        }
        Map<String, Integer> found = columns;
        List<String> missing = HEADERS.stream().filter(h -> !found.containsKey(h)).toList();
        if (!missing.isEmpty()) {
            throw BusinessException.bad("模板格式不正确，缺少列：" + String.join("、", missing)
                    + "。请下载空白模板后按表头填写");
        }

        List<RawRow> rows = new ArrayList<>();
        for (int i = headIndex + 1; i < raw.size(); i++) {
            Map<Integer, ReadCellData<?>> data = raw.get(i);
            int size = data.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1;
            List<ReadCellData<?>> cells = new ArrayList<>(Collections.nCopies(size, null));
            data.forEach((idx, cell) -> cells.set(idx, cell));
            rows.add(new RawRow(i + 1, columns, cells));
        }
        if (rows.isEmpty()) {
            throw BusinessException.bad("文件里没有数据行，请按模板填写学员后上传");
        }
        return rows;
    }

    // ==================== 单元格取值与解析 ====================

    /** 单元格的文本：文本原样去空格；数字按 plain 字符串（手机号、卡号不会变成科学计数法）；空单元格为空串 */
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

    /** 导入模板的剩余课时列：v1.9.0 起接受 0.5 步进的小数（如 10.5） */
    private static BigDecimal parseLessonCount(String text) {
        try {
            BigDecimal bd = new BigDecimal(text);
            if (bd.compareTo(BigDecimal.ZERO) < 0 || !LessonHours.isHalfStep(bd)) {
                throw new NumberFormatException();
            }
            return bd.setScale(1, java.math.RoundingMode.HALF_UP);
        } catch (ArithmeticException | NumberFormatException e) {
            throw BusinessException.bad("剩余课时「" + text + "」须为不小于 0 的数，且按 0.5 递增（如 10、10.5）");
        }
    }

    /** 日期列：Excel 日期单元格按序列号换算；文本支持 2016-06-13、2016/6/13、2016.6.13、2016年6月13日、20160613 */
    private static LocalDate parseDate(ReadCellData<?> cell, String column) {
        if (cell != null && cell.getNumberValue() != null) {
            BigDecimal n = cell.getNumberValue();
            // 没设日期格式的纯数字：8 位数按 20160613 认，其余按 Excel 序列号认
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

    /** 日期时间列（报名时间）：日期必填、时间可选（缺省 00:00） */
    private static LocalDateTime parseDateTime(ReadCellData<?> cell, String column) {
        if (cell != null && cell.getNumberValue() != null && isDateFormatted(cell)) {
            BigDecimal n = cell.getNumberValue();
            LocalDate d = fromSerial(n);
            // 序列号的小数部分是一天里的时间（0.5 = 中午 12 点）
            BigDecimal frac = n.subtract(n.setScale(0, java.math.RoundingMode.FLOOR));
            long seconds = frac.multiply(BigDecimal.valueOf(24 * 3600L))
                    .setScale(0, java.math.RoundingMode.HALF_UP).longValue();
            return LocalDateTime.of(d, LocalTime.ofSecondOfDay(Math.min(seconds, 86399)));
        }
        return parseTextDateTime(cellText(cell), column);
    }

    private static LocalDateTime parseTextDateTime(String text, String column) {
        LocalDate d = parseTextDate(text, column);
        LocalTime t = LocalTime.MIDNIGHT;
        if (!isBlank(text)) {
            Matcher m = TEXT_TIME.matcher(text);
            if (m.find()) {
                t = toTime(m.group(1), m.group(2), m.group(3), text, column);
            }
        }
        return LocalDateTime.of(d, t);
    }

    private static LocalTime toTime(String h, String m, String s, String raw, String column) {
        try {
            return LocalTime.of(Integer.parseInt(h), Integer.parseInt(m),
                    s == null ? 0 : Integer.parseInt(s));
        } catch (DateTimeException | NumberFormatException e) {
            throw BusinessException.bad(column + "「" + raw + "」里的时间不有效，请填 18:08 这样的时间");
        }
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
