package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.RecordQueryDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.Student;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.vo.ConsumptionVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 消课记录按姓名检索（v1.2.0）：教练只能检索到所带学员的记录，非所属不可；
 * 未关联教练档案的教练账号必须被拒绝，不能因归属条件为空而看到全馆记录。
 */
class RecordNameSearchTest extends ServiceTestBase {

    @Autowired
    private ConsumptionService consumptionService;

    private RecordQueryDTO search(String keyword) {
        RecordQueryDTO q = new RecordQueryDTO();
        q.setStudentName(keyword);
        return q;
    }

    @Test
    void nameSearchRespectsCoachScope() {
        Coach a = insertCoach("检索甲教练");
        Coach b = insertCoach("检索乙教练");
        Student mine = insertStudent("王小明", 10, a.getId());
        Student other = insertStudent("王小华", 10, b.getId());
        insertRecord(mine.getId(), 10, 9);
        insertRecord(other.getId(), 10, 9);
        insertRecord(insertStudent("李同学", 10, a.getId()).getId(), 10, 9);

        // 教练：姓名命中两条，但只有所带学员的那条可见
        List<ConsumptionVO> coachRows = consumptionService.page(search("王"), coach(a.getId())).getList();
        assertEquals(1, coachRows.size());
        assertEquals("王小明", coachRows.get(0).getStudentName());

        // 管理侧：全部可见
        assertEquals(2, consumptionService.page(search("王"), manager()).getList().size());
        assertEquals(3, consumptionService.page(search(null), manager()).getTotal());
    }

    @Test
    void unlimitedStudentRecordCarriesFlag() {
        Student u = insertUnlimitedStudent("不限次记录学员", null);
        insertRecord(u.getId(), 0, 0);

        ConsumptionVO row = consumptionService.page(new RecordQueryDTO(), manager()).getList().get(0);
        assertTrue(row.getUnlimited(), "记录带出学员的不限次标记，前端据此隐藏课时列并加姓名后缀");
    }

    @Test
    void coachWithoutProfileIsRejected() {
        Student any = insertStudent("任意学员", 10, 1L);
        insertRecord(any.getId(), 10, 9);
        LoginUser coachWithoutProfile = coach(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> consumptionService.page(new RecordQueryDTO(), coachWithoutProfile));
        assertEquals(403, ex.getCode());
        assertEquals(403, assertThrows(BusinessException.class,
                () -> consumptionService.todayCount(coachWithoutProfile)).getCode());
    }
}
