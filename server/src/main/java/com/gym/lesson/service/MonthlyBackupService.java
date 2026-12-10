package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.MonthlyBackupConfirmDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.StudentBackupLog;
import com.gym.lesson.mapper.StudentBackupLogMapper;
import com.gym.lesson.mapper.StudentMapper;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.vo.MonthlyBackupStatusVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 月度学员数据本地备份（v1.3.0）：
 * 每自然月提醒一次（分馆长 / 超管），由操作人手动确认后导出全部在册学员 Excel 至本地建档文件夹，
 * 并登记本月已备份状态（当月不再重复弹窗打扰）。仅备份学员数据。
 */
@Service
@RequiredArgsConstructor
public class MonthlyBackupService {

    private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyy-MM");

    private final StudentBackupLogMapper backupLogMapper;
    private final StudentMapper studentMapper;
    private final ExportService exportService;
    private final OperationLogService logService;

    /** 查询本月备份状态与最近 12 条备份记录 */
    public MonthlyBackupStatusVO status(LoginUser op) {
        assertManager(op);
        String currentMonth = LocalDate.now().format(YM);
        long monthCount = backupLogMapper.selectCount(new LambdaQueryWrapper<StudentBackupLog>()
                .eq(StudentBackupLog::getBackupMonth, currentMonth));
        long activeStudents = studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                .eq(Student::getIsArchived, 0));
        List<StudentBackupLog> logs = backupLogMapper.selectList(new LambdaQueryWrapper<StudentBackupLog>()
                .orderByDesc(StudentBackupLog::getCreatedAt)
                .orderByDesc(StudentBackupLog::getId)
                .last("LIMIT 12"));

        MonthlyBackupStatusVO vo = new MonthlyBackupStatusVO();
        vo.setCurrentMonth(currentMonth);
        vo.setBackedUpThisMonth(monthCount > 0);
        vo.setStudentCount(activeStudents);
        if (!logs.isEmpty()) {
            StudentBackupLog latest = logs.get(0);
            vo.setLastBackupAt(latest.getCreatedAt());
            vo.setLastBackupBy(latest.getOperatorName());
            vo.setLastFileName(latest.getFileName());
            vo.setLastFolderName(latest.getFolderName());
        }
        vo.setRecentLogs(logs.stream().map(this::toItem).toList());
        return vo;
    }

    /** 生成全部在册学员数据的 Excel 备份文件 */
    public ExportService.FileVO generateFile(LoginUser op) {
        assertManager(op);
        return exportService.exportStudentsForBackup(op);
    }

    /** 手动确认本月备份完成（本地文件写入/下载成功后调用） */
    @Transactional(rollbackFor = Exception.class)
    public MonthlyBackupStatusVO confirm(LoginUser op, MonthlyBackupConfirmDTO dto) {
        assertManager(op);
        LocalDate today = LocalDate.now();
        String currentMonth = today.format(YM);
        long activeStudents = studentMapper.selectCount(new LambdaQueryWrapper<Student>()
                .eq(Student::getIsArchived, 0));
        String fileName = (dto != null && dto.getFileName() != null && !dto.getFileName().isBlank())
                ? dto.getFileName().trim()
                : "学员数据备份_" + currentMonth + "_" + today + ".xlsx";
        String folderName = (dto != null && dto.getFolderName() != null)
                ? dto.getFolderName().trim()
                : "";

        StudentBackupLog record = new StudentBackupLog();
        record.setBackupMonth(currentMonth);
        record.setBranchId(com.gym.lesson.security.BranchScope.of(op));
        record.setFileName(fileName);
        record.setFolderName(folderName);
        record.setStudentCount((int) activeStudents);
        record.setOperatorId(op.getId());
        record.setOperatorName(op.getRealName() == null ? op.getUsername() : op.getRealName());
        backupLogMapper.insert(record);

        String targetDesc = folderName.isEmpty() ? fileName : folderName + "/" + fileName;
        logService.record(op, "MONTHLY_BACKUP", currentMonth,
                "手动确认月度学员数据备份（" + activeStudents + " 名学员）：" + targetDesc);
        return status(op);
    }

    private MonthlyBackupStatusVO.BackupLogItem toItem(StudentBackupLog l) {
        MonthlyBackupStatusVO.BackupLogItem item = new MonthlyBackupStatusVO.BackupLogItem();
        item.setId(l.getId());
        item.setBackupMonth(l.getBackupMonth());
        item.setFileName(l.getFileName());
        item.setFolderName(l.getFolderName() == null ? "" : l.getFolderName());
        item.setStudentCount(l.getStudentCount() == null ? 0 : l.getStudentCount());
        item.setOperatorName(l.getOperatorName());
        item.setCreatedAt(l.getCreatedAt());
        return item;
    }

    private void assertManager(LoginUser op) {
        if (!RoleConst.isManager(op.getRole())) {
            throw BusinessException.forbidden("仅分馆长/超管可执行学员数据备份");
        }
    }
}
