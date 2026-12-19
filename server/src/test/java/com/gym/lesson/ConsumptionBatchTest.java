package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.vo.ConsumeResultVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 批量消课用例（PRD FR-07 验收要点 + QA-CHECKLIST 7.1/7.2）：
 * - 成功路径：扣减正确、记录含操作人与来源；
 * - 事务原子性：任一学员课时不足 → 整批回滚、无部分成功（继承单机版语义）。
 */
class ConsumptionBatchTest extends ServiceTestBase {

    @Autowired
    private ConsumptionService consumptionService;

    @Test
    void batchConsumeSuccess() {
        Student a = insertStudent("学员甲", 5, null);
        Student b = insertStudent("学员乙", 2, null);

        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(a.getId(), b.getId()));
        List<ConsumeResultVO> results = consumptionService.consumeBatch(dto, manager());

        assertEquals(2, results.size());
        assertLessons(5, results.get(0).getBefore());
        assertLessons(4, results.get(0).getAfter());
        assertLessons(2, results.get(1).getBefore());
        assertLessons(1, results.get(1).getAfter());

        // 余额正确扣减
        assertLessons(4, studentMapper.selectById(a.getId()).getLessonCount());
        assertLessons(1, studentMapper.selectById(b.getId()).getLessonCount());

        // 记录含操作人与来源 BATCH（PRD 4.7.1 规则 3）
        var records = consumptionMapper.selectList(null);
        assertEquals(2, records.size());
        records.forEach(r -> {
            assertEquals(Long.valueOf(999L), r.getOperatorId());
            assertEquals("BATCH", r.getSource());
            assertNotNull(r.getConsumeTime());
        });
    }

    @Test
    void batchConsumeRollbackWhenInsufficient() {
        Student a = insertStudent("学员甲", 2, null);
        Student b = insertStudent("无课时学员", 0, null);

        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(a.getId(), b.getId()));

        // 整批失败，错误信息点名课时不足者（PRD 4.7.1）
        BusinessException ex = assertThrows(BusinessException.class,
                () -> consumptionService.consumeBatch(dto, manager()));
        assertTrue(ex.getMessage().contains("无课时学员"));
        assertTrue(ex.getMessage().contains("剩余课时不足"));

        // 回滚验证：A 课时未变、无任何消课记录（无部分成功）
        assertLessons(2, studentMapper.selectById(a.getId()).getLessonCount());
        assertEquals(0, consumptionMapper.selectCount(null));
    }

    @Test
    void batchConsumeEmptyRejected() {
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of());
        assertThrows(BusinessException.class,
                () -> consumptionService.consumeBatch(dto, manager()));
    }

    @Test
    void precheckReturnsTodayCountAndWarnings() {
        Student a = insertStudent("学员甲", 5, null);
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(a.getId()));

        consumptionService.consumeBatch(dto, manager());

        var items = consumptionService.precheck(List.of(a.getId()), manager());
        assertEquals(1, items.size());
        assertEquals(1L, items.get(0).getTodayCount());
        assertTrue(items.get(0).getSufficient());

        // 再消一次后，预检当日次数 = 2（供前端确认弹窗提示当日重复消课）
        consumptionService.consumeBatch(dto, manager());
        items = consumptionService.precheck(List.of(a.getId()), manager());
        assertEquals(2L, items.get(0).getTodayCount());
    }
}
