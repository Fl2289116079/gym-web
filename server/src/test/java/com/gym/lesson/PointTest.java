package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.dto.BatchConsumeDTO;
import com.gym.lesson.dto.PointAddDTO;
import com.gym.lesson.entity.PointLog;
import com.gym.lesson.entity.Student;
import com.gym.lesson.entity.SysUser;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.security.RoleConst;
import com.gym.lesson.service.ConsumptionService;
import com.gym.lesson.service.PointService;
import com.gym.lesson.vo.ConsumeResultVO;
import com.gym.lesson.vo.PointLogVO;
import com.gym.lesson.vo.PointResultVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 积分用例（PRD 4.13 FR-15 验收要点）：
 * 每日上课积分每自然日只发一次、随消课整批回滚、并发不重复；手工增加留痕；数据范围隔离。
 */
class PointTest extends ServiceTestBase {

    @Autowired
    private ConsumptionService consumptionService;
    @Autowired
    private PointService pointService;

    private void consume(Long... studentIds) {
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(studentIds));
        consumptionService.consumeBatch(dto, manager());
    }

    private int balance(Student s) {
        return studentMapper.selectById(s.getId()).getPointCount();
    }

    private PointAddDTO addDto(int points, String remark) {
        PointAddDTO d = new PointAddDTO();
        d.setPoints(points);
        d.setRemark(remark);
        return d;
    }

    @Test
    void dailyRewardGrantedOncePerDay() {
        Student s = insertStudent("积分学员", 10, null);
        BatchConsumeDTO dto = new BatchConsumeDTO();
        dto.setStudentIds(List.of(s.getId()));
        List<ConsumeResultVO> first = consumptionService.consumeBatch(dto, manager());
        assertEquals(PointService.DAILY_REWARD, first.get(0).getPointDelta());
        assertEquals(PointService.DAILY_REWARD, balance(s));

        // 流水：类型/增减/前后值/操作人/关联消课记录/奖励日（PRD 4.13 规则 4）
        PointLog log = pointLogMapper.selectList(null).get(0);
        assertEquals(PointLog.TYPE_DAILY_REWARD, log.getType());
        assertEquals(PointService.DAILY_REWARD, log.getDelta());
        assertEquals(0, log.getBeforeCount());
        assertEquals(PointService.DAILY_REWARD, log.getAfterCount());
        assertEquals(Long.valueOf(999L), log.getOperatorId());
        assertNotNull(log.getRecordId());
        assertEquals(LocalDate.now(), log.getRewardDate());
        assertNotNull(log.getCreatedAt());

        // 同日第二、第三次消课：课时照扣，积分不再增加（每自然日至多 300）
        List<ConsumeResultVO> second = consumptionService.consumeBatch(dto, manager());
        consumptionService.consumeBatch(dto, manager());
        assertEquals(0, second.get(0).getPointDelta());
        assertLessons(7, studentMapper.selectById(s.getId()).getLessonCount());
        assertEquals(PointService.DAILY_REWARD, balance(s));
        assertEquals(1, pointLogMapper.selectCount(null));
    }

    @Test
    void dailyRewardRollsBackWithBatch() {
        Student a = insertStudent("有课学员", 10, null);
        Student b = insertStudent("无课学员", 0, null);

        // 整批因课时不足回滚：积分与「今日已发放」标记都不能留下
        assertThrows(BusinessException.class, () -> consume(a.getId(), b.getId()));
        assertEquals(0, balance(a));
        assertEquals(0, pointLogMapper.selectCount(null));
        assertEquals(PointService.DAILY_REWARD, pointService.dailyRewardPreview(
                studentMapper.selectById(a.getId())), "回滚后仍应可发放");

        consume(a.getId());
        assertEquals(PointService.DAILY_REWARD, balance(a));
    }

    @Test
    void uniqueIndexBlocksDuplicateRewardAndRollsBackConsume() {
        Student s = insertStudent("标记丢失学员", 10, null);
        // 模拟发放标记丢失：流水里已有今日奖励，但学员行上的发放日为空，代码判定会放行
        PointLog dirty = new PointLog();
        dirty.setStudentId(s.getId());
        dirty.setDelta(PointService.DAILY_REWARD);
        dirty.setBeforeCount(0);
        dirty.setAfterCount(PointService.DAILY_REWARD);
        dirty.setType(PointLog.TYPE_DAILY_REWARD);
        dirty.setRewardDate(LocalDate.now());
        pointLogMapper.insert(dirty);

        // 唯一索引拦下第二笔奖励（PRD 6.5.7 规则 3）；积分写入失败时消课一并回滚
        assertThrows(DataIntegrityViolationException.class, () -> consume(s.getId()));
        Student after = studentMapper.selectById(s.getId());
        assertLessons(10, after.getLessonCount(), "消课随积分失败一并回滚");
        assertEquals(0, after.getPointCount());
        assertEquals(0, consumptionMapper.selectCount(null));
        assertEquals(1, pointLogMapper.selectCount(null), "未写入第二条今日奖励");
    }

    @Test
    void concurrentConsumeAwardsDailyRewardOnce() throws InterruptedException {
        Student s = insertStudent("并发积分学员", 5, null);
        int threads = 6;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger awarded = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    BatchConsumeDTO dto = new BatchConsumeDTO();
                    dto.setStudentIds(List.of(s.getId()));
                    List<ConsumeResultVO> r = consumptionService.consumeBatch(dto, manager());
                    success.incrementAndGet();
                    awarded.addAndGet(r.get(0).getPointDelta());
                } catch (BusinessException expectedOnExhausted) {
                    // 课时耗尽后的尝试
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
        assertEquals(PointService.DAILY_REWARD, awarded.get(), "6 次并发消课只发放一次每日积分");
        assertEquals(PointService.DAILY_REWARD, balance(s));
        assertEquals(1, pointLogMapper.selectCount(null));
    }

    @Test
    void manualAddAccumulatesAndKeepsLog() {
        Student s = insertStudent("手工积分学员", 10, null);

        PointResultVO r1 = pointService.addManual(manager(), s.getId(), addDto(50, "比赛获奖"));
        assertEquals(0, r1.getBefore());
        assertEquals(50, r1.getAfter());
        assertEquals(50, r1.getDelta());

        PointResultVO r2 = pointService.addManual(manager(), s.getId(), addDto(10, "  "));
        assertEquals(50, r2.getBefore());
        assertEquals(60, r2.getAfter());

        List<PointLog> logs = pointLogMapper.selectList(null);
        assertEquals(2, logs.size());
        PointLog l1 = logs.get(0);
        assertEquals(PointLog.TYPE_MANUAL, l1.getType());
        assertEquals(50, l1.getDelta());
        assertEquals("比赛获奖", l1.getRemark());
        assertEquals(Long.valueOf(999L), l1.getOperatorId());
        assertEquals("", logs.get(1).getRemark(), "空白备注存为空串");
        assertEquals(2, logMapper.selectCount(null), "每次手工增加记一条操作日志");

        // 手工增加不影响当日上课奖励
        consume(s.getId());
        assertEquals(360, balance(s));

        // 服务端兜底：只增不减
        assertThrows(BusinessException.class,
                () -> pointService.addManual(manager(), s.getId(), addDto(0, null)));
        assertThrows(BusinessException.class,
                () -> pointService.addManual(manager(), s.getId(), addDto(-5, null)));
        assertThrows(BusinessException.class,
                () -> pointService.addManual(manager(), s.getId(), addDto(PointService.MANUAL_MAX + 1, null)));
    }

    @Test
    void scopeIsolation() {
        Student mine = insertStudent("教练甲的学员", 10, 1L);
        Student other = insertStudent("教练乙的学员", 10, 2L);
        LoginUser coachA = coachWithAccount(1L);
        LoginUser student = studentUser(mine.getId());

        // 教练：非所带学员不能增加、不能查看流水（403）
        assertForbidden(() -> pointService.addManual(coachA, other.getId(), addDto(10, null)));
        assertForbidden(() -> pointService.pageLogs(other.getId(), new PageParam(), coachA));
        assertEquals(0, balance(other));

        // 教练：所带学员可以
        pointService.addManual(coachA, mine.getId(), addDto(10, null));
        assertEquals(1, pointService.pageLogs(mine.getId(), new PageParam(), coachA).getList().size());

        // 学员：不能增加积分；只能看本人流水
        assertForbidden(() -> pointService.addManual(student, mine.getId(), addDto(10, null)));
        assertForbidden(() -> pointService.pageLogs(other.getId(), new PageParam(), student));
        List<PointLogVO> own = pointService.pageLogs(mine.getId(), new PageParam(), student).getList();
        assertEquals(1, own.size());
        assertEquals("测试教练", own.get(0).getOperatorName(), "流水带操作人姓名");

        // 管理侧：本馆全部可增加、可查；归档学员不可操作
        pointService.addManual(manager(), other.getId(), addDto(10, null));
        assertEquals(1, pointService.pageLogs(other.getId(), new PageParam(), manager()).getList().size());
        studentMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<Student>()
                .eq(Student::getId, other.getId()).set(Student::getIsArchived, 1));
        assertForbidden(() -> pointService.addManual(manager(), other.getId(), addDto(10, null)));
    }

    @Test
    void logsOrderedNewestFirstAndPaged() {
        Student s = insertStudent("分页积分学员", 30, null);
        consume(s.getId());
        pointService.addManual(manager(), s.getId(), addDto(1, "第2条"));
        pointService.addManual(manager(), s.getId(), addDto(2, "第3条"));

        PageParam q = new PageParam();
        q.setPageSize(2);
        var page1 = pointService.pageLogs(s.getId(), q, manager());
        assertEquals(3, page1.getTotal());
        assertEquals(2, page1.getList().size());
        assertEquals("第3条", page1.getList().get(0).getRemark(), "倒序：最新在前");
        assertEquals("第2条", page1.getList().get(1).getRemark());

        q.setPageNum(2);
        var page2 = pointService.pageLogs(s.getId(), q, manager());
        assertEquals(PointLog.TYPE_DAILY_REWARD, page2.getList().get(0).getType());
        assertEquals(1, page2.getList().size());
    }

    /** 带真实账号的教练操作者：流水联表取操作人姓名，登录态里的账号 ID 必须在 sys_user 中存在 */
    private LoginUser coachWithAccount(Long coachId) {
        SysUser u = new SysUser();
        u.setUsername("13700000001");
        u.setPassword("unused-in-tests");
        u.setRealName("测试教练");
        u.setRole(RoleConst.COACH);
        u.setBranchId(1L);
        u.setStatus(1);
        u.setLoginFailCnt(0);
        userMapper.insert(u);
        LoginUser lu = coach(coachId);
        lu.setId(u.getId());
        return lu;
    }

    private void assertForbidden(Runnable action) {
        BusinessException ex = assertThrows(BusinessException.class, action::run);
        assertEquals(403, ex.getCode());
    }
}
