package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.LessonAdjustLog;
import com.gym.lesson.dto.AdjustDTO;
import com.gym.lesson.dto.RenewDTO;
import com.gym.lesson.dto.StudentUpsertDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.StudentService;
import com.gym.lesson.vo.AdjustResultVO;
import com.gym.lesson.vo.RenewResultVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 续费与课时调整用例（PRD FR-05/FR-06 验收要点 + QA-CHECKLIST 5.x/6.x）。
 */
class RenewAndAdjustTest extends ServiceTestBase {

    @Autowired
    private StudentService studentService;

    private StudentUpsertDTO validDto(String name, Long coachId) {
        StudentUpsertDTO d = new StudentUpsertDTO();
        d.setName(name);
        d.setBirthDate(LocalDate.of(2016, 6, 1));
        d.setParentPhone("13811112222");
        d.setProject("跆拳道");
        d.setLessonCount(bd(5));
        d.setRegistrationPrice(new BigDecimal("2000.00"));
        d.setExpireDate(LocalDate.now().plusMonths(3));
        d.setLessonType("1小时/次");
        d.setRemark("备注");
        // 所属教练必填（v1.2.0），且须是在职教练
        d.setCoachId(coachId);
        return d;
    }

    @Test
    void createStudentViaServiceValidatesDict() {
        Coach c = insertCoach("王教练");
        Long id = studentService.create(manager(), validDto("表单学员", c.getId()));
        assertNotNull(id);
        assertLessons(5, studentMapper.selectById(id).getLessonCount());

        // 项目不在字典 → 拦截
        StudentUpsertDTO bad = validDto("非法项目", c.getId());
        bad.setProject("不存在项目");
        assertThrows(BusinessException.class, () -> studentService.create(manager(), bad));
        assertEquals(1L, studentMapper.selectCount(null), "被拦截的新增不落库");
    }

    @Test
    void renewAddsLessonsExtendsExpiryAndKeepsHistory() {
        Student s = insertStudent("续费学员", 5, null);
        LocalDate newExpire = LocalDate.now().plusMonths(12);

        RenewDTO dto = new RenewDTO();
        dto.setPrice(new BigDecimal("1500.00"));
        dto.setLessonCount(bd(10));
        dto.setExpireDate(newExpire);
        dto.setRemark("年卡续费");
        RenewResultVO r = studentService.renew(manager(), s.getId(), dto);

        assertLessons(5, r.getBefore());
        assertLessons(15, r.getAfter());
        // 事务三件事：课时累加 + 到期更新 + 历史留痕（PRD 4.5 规则 2）
        Student after = studentMapper.selectById(s.getId());
        assertLessons(15, after.getLessonCount());
        assertEquals(newExpire, after.getExpireDate());
        assertEquals(1, renewalMapper.selectCount(null));
        var renewal = renewalMapper.selectList(null).get(0);
        assertEquals(new BigDecimal("1500.00"), renewal.getPrice());
        assertLessons(10, renewal.getLessonCount());
        assertEquals(999L, renewal.getOperatorId());
    }

    @Test
    void renewWithoutExpiryKeepsDate() {
        Student s = insertStudent("只加课时学员", 2, null);
        LocalDate before = s.getExpireDate();

        RenewDTO dto = new RenewDTO();
        dto.setPrice(new BigDecimal("500.00"));
        dto.setLessonCount(bd(5));
        dto.setExpireDate(null);
        studentService.renew(manager(), s.getId(), dto);

        Student after = studentMapper.selectById(s.getId());
        assertLessons(7, after.getLessonCount());
        assertEquals(before, after.getExpireDate(), "不带新到期日时到期时间不变（PRD 4.5 规则）");
        var renewal = renewalMapper.selectList(null).get(0);
        assertNull(renewal.getExpireDate());
    }

    @Test
    void adjustPositiveAndNegative() {
        Student s = insertStudent("调整学员", 5, null);

        AdjustDTO dto = new AdjustDTO();
        dto.setDelta(bd(3));
        dto.setReason("活动赠送");
        AdjustResultVO r = studentService.adjust(manager(), s.getId(), dto);
        assertLessons(8, r.getAfter());
        // 留痕：含原因/前后值/操作人（PRD FR-06 规则 3）
        LessonAdjustLog logRow = adjustMapper.selectList(null).get(0);
        assertLessons(3, logRow.getDelta());
        assertEquals("活动赠送", logRow.getReason());
        assertEquals(999L, logRow.getOperatorId());

        // 负向调整到负数 → 拦截（QA 6.2）
        AdjustDTO neg = new AdjustDTO();
        neg.setDelta(bd(-9));
        neg.setReason("扣错更正");
        BusinessException ex = assertThrows(BusinessException.class,
                () -> studentService.adjust(manager(), s.getId(), neg));
        assertTrue(ex.getMessage().contains("不能为负"));
        assertLessons(8, studentMapper.selectById(s.getId()).getLessonCount());

        // 原因必填（QA 6.3）
        AdjustDTO noReason = new AdjustDTO();
        noReason.setDelta(bd(1));
        noReason.setReason("");
        assertThrows(BusinessException.class,
                () -> studentService.adjust(manager(), s.getId(), noReason));
    }

    @Test
    void archiveKeepsHistory() {
        Student s = insertStudent("归档学员", 5, null);
        studentService.renew(manager(), s.getId(), renewDto());
        studentService.archive(manager(), s.getId());

        Student after = studentMapper.selectById(s.getId());
        assertEquals(1, after.getIsArchived(), "归档=逻辑删除标记");
        assertEquals(1, renewalMapper.selectCount(null), "历史续费记录保留（PRD 4.3 删除规则）");
    }

    @Test
    void coachAdjustLimitedToPlusOne() {
        Student s = insertStudent("教练学员", 5, 1L);
        AdjustDTO dto = new AdjustDTO();
        dto.setDelta(bd(3));
        dto.setReason("越权调整");
        assertThrows(BusinessException.class,
                () -> studentService.adjust(coach(1L), s.getId(), dto));
        assertLessons(5, studentMapper.selectById(s.getId()).getLessonCount());

        // 权限内 +1 可行
        AdjustDTO ok = new AdjustDTO();
        ok.setDelta(bd(1));
        ok.setReason("补课赠送");
        assertLessons(6, studentService.adjust(coach(1L), s.getId(), ok).getAfter());
    }

    private RenewDTO renewDto() {
        RenewDTO dto = new RenewDTO();
        dto.setPrice(new BigDecimal("800.00"));
        dto.setLessonCount(bd(8));
        dto.setExpireDate(LocalDate.now().plusMonths(6));
        return dto;
    }
}
