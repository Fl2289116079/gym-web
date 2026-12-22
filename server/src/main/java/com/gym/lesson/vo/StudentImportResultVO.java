package com.gym.lesson.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 学员批量导入的结果（v1.6.0）。导入是整份文件原子的：任意一行有错则一行都不导入，
 * 把错误清单返回给前端让馆方改完再传；没有错误时才落库。
 * 与库里已有学员「姓名 + 手机号码」相同的行不算错，按覆盖更新处理，明细见 updatedRows。
 */
@Data
public class StudentImportResultVO {

    /** 文件里的数据行数（不含表头） */
    private int total;

    /** 新导入的学员数 */
    private int imported;

    /** 覆盖更新的学员数（系统里已有姓名+手机号码相同的学员） */
    private int updated;

    /** 有错误的行（非空即表示整份文件都没有导入） */
    private List<RowIssue> errors = new ArrayList<>();

    /** 覆盖更新的行明细（哪一行更新了系统里哪位学员） */
    private List<RowIssue> updatedRows = new ArrayList<>();

    @Data
    public static class RowIssue {
        /** Excel 里的行号（表头是第 1 行） */
        private int row;
        /** 该行的学员姓名（读不到时为空） */
        private String name;
        private String reason;

        public RowIssue() {
        }

        public RowIssue(int row, String name, String reason) {
            this.row = row;
            this.name = name;
            this.reason = reason;
        }
    }
}
