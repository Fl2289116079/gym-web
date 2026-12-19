package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.entity.Student;
import com.gym.lesson.service.ConsumptionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 并发消课用例（PRD NFR-12 / QA-CHECKLIST 7.4）：
 * 6 个线程并发对同一学员（剩余 5 课时）各消 1 课，必须恰好成功 5 次：
 * - 不超扣（余额不为负、恰为 0）；
 * - 每次成功都恰好产生一条消课记录；
 * - before/after 快照不重复（4,3,2,1,0 各出现一次）。
 */
class ConsumptionConcurrencyTest extends ServiceTestBase {

    @Autowired
    private ConsumptionService consumptionService;

    @Test
    void noOverConsumeUnderConcurrency() throws InterruptedException {
        Student s = insertStudent("并发学员", 5, null);
        int threads = 6;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    BatchConsumeDTO dto = new BatchConsumeDTO();
                    dto.setStudentIds(List.of(s.getId()));
                    consumptionService.consumeBatch(dto, manager());
                    success.incrementAndGet();
                } catch (BusinessException expectedOnExhausted) {
                    // 课时耗尽后继续尝试 → 业务异常，计入失败
                } catch (Exception e) {
                    // 其他异常视为用例失败（吞掉计数，仅打印）
                    e.printStackTrace();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(60, TimeUnit.SECONDS), "并发任务超时");
        pool.shutdown();

        assertEquals(5, success.get(), "恰好成功 5 次（不超扣）");
        Student after = studentMapper.selectById(s.getId());
        assertLessons(0, after.getLessonCount(), "余额恰为 0，不允许负数");
        assertEquals(5L, consumptionMapper.selectCount(null), "恰好 5 条消课记录");

        // 快照校验：after 序列 = {4,3,2,1,0} 各一次
        Set<Integer> afterSnapshots = consumptionMapper.selectList(null).stream()
                .map(r -> r.getAfterCount().intValue()).collect(Collectors.toSet());
        assertEquals(Set.of(4, 3, 2, 1, 0), afterSnapshots);
    }
}
