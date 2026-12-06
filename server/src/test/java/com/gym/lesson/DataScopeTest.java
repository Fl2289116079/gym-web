package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.StudentDetailVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 数据范围隔离用例（PRD 3.2 / 6.5.3 / QA-CHECKLIST 1.4、12.2）：
 * 教练只能查看所带学员；学员只能查看本人；越权一律 403。
 */
class DataScopeTest extends ServiceTestBase {

    @Autowired
    private StudentService studentService;

    @Test
    void coachCanOnlyViewOwnStudents() {
        Student own = insertStudent("我的学员", 5, 10L);
        Student other = insertStudent("别人家的学员", 5, 20L);
        LoginUser coach = coach(10L);

        // 所带学员可见
        StudentDetailVO detail = studentService.detail(own.getId(), coach);
        assertEquals("我的学员", detail.getStudent().getName());

        // 非所带学员 → 403（QA 1.4）
        BusinessException ex = assertThrows(BusinessException.class,
                () -> studentService.detail(other.getId(), coach));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("不由您负责"));
    }

    @Test
    void studentCanOnlyViewSelf() {
        Student me = insertStudent("本人学员", 5, null);
        Student other = insertStudent("他人学员", 5, null);
        LoginUser studentOp = studentUser(me.getId());

        assertEquals("本人学员", studentService.detail(me.getId(), studentOp).getStudent().getName());

        // 学员访问他人 → 403（QA 12.2）
        BusinessException ex = assertThrows(BusinessException.class,
                () -> studentService.detail(other.getId(), studentOp));
        assertEquals(403, ex.getCode());
        assertTrue(ex.getMessage().contains("仅可查看本人"));
    }

    @Test
    void coachCannotRenewOrMaintainArchive() {
        Student own = insertStudent("教练学员", 5, 10L);

        // 教练不能删除/归档学员（权限矩阵：不能修改基础档案）
        BusinessException ex = assertThrows(BusinessException.class,
                () -> studentService.archive(coach(10L), own.getId()));
        assertEquals(403, ex.getCode());
    }

    @Test
    void coachListingForcedToOwnStudents() {
        insertStudent("我的学员", 5, 10L);
        insertStudent("别人家的学员", 5, 20L);

        com.gym.lesson.dto.StudentQueryDTO q = new com.gym.lesson.dto.StudentQueryDTO();
        var page = studentService.page(q, coach(10L));
        assertEquals(1, page.getTotal());
        assertEquals("我的学员", page.getList().get(0).getName());
    }
}
