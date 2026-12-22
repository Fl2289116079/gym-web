package com.gym.lesson.config;

import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import com.gym.lesson.security.BranchScope;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.LongValue;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 分馆数据隔离的 SQL 改写规则（v1.5.0）：带 branch_id 的业务表，在 SQL 层自动追加 branch_id 条件
 * （查询、更新、删除追加 WHERE 条件，插入自动补 branch_id，联表时给被关联的表追加条件）。
 *
 * 放在数据层而不是各个 Service 里逐处拼条件：业务表与查询点很多，漏一处就是跨馆泄露；
 * 在这里统一处理，之后新增的查询只要落在这些表上就自动受约束。
 * 当前没有分馆上下文（超管、定时任务、启动初始化）时全部放行。
 *
 * 不带 branch_id 的表（分馆、字典、参数配置、数据快照）是全馆共用的配置，不参与过滤。
 */
@Component
public class BranchLineHandler implements TenantLineHandler {

    /** 带 branch_id、需要按分馆隔离的表（小写） */
    static final Set<String> TENANT_TABLES = Set.of(
            "student", "coach", "sys_user",
            "renewal_record", "consumption_record", "lesson_adjust_log", "point_log",
            "student_coach", "point_preset", "student_backup_log", "operation_log",
            "schedule_class", "schedule_class_student", "schedule_lesson", "schedule_lesson_student",
            "schedule_leave", "schedule_booking", "notification");

    @Override
    public Expression getTenantId() {
        Long branchId = BranchScope.get();
        if (branchId == null) {
            // ignoreTable 已经在上下文缺失时放行，走到这里说明调用顺序被破坏：宁可报错也不能不带条件查全库
            throw new IllegalStateException("分馆数据范围缺失，已拒绝执行未限定分馆的查询");
        }
        return new LongValue(branchId);
    }

    @Override
    public String getTenantIdColumn() {
        return "branch_id";
    }

    @Override
    public boolean ignoreTable(String tableName) {
        if (BranchScope.get() == null) {
            return true;
        }
        String name = tableName.replace("`", "").replace("\"", "").trim().toLowerCase();
        return !TENANT_TABLES.contains(name);
    }
}
