package com.gym.lesson;

import com.gym.lesson.common.BusinessException;
import com.gym.lesson.common.PageParam;
import com.gym.lesson.dto.PointAddDTO;
import com.gym.lesson.entity.Coach;
import com.gym.lesson.entity.PointLog;
import com.gym.lesson.entity.Student;
import com.gym.lesson.security.LoginUser;
import com.gym.lesson.service.PointService;
import com.gym.lesson.vo.PointResultVO;
import com.gym.lesson.vo.PointStudentVO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 积分增减与积分栏目（v1.2.0，PRD 4.13 规则 3 / 页面落点）：
 * 扣减留痕且余额不为负；栏目按姓名排序、可检索，教练只看所带学员，学员不可用。
 */
class PointDeductAndListTest extends ServiceTestBase {

    @Autowired
    private PointService pointService;

    private PointAddDTO dto(int points, String remark) {
        PointAddDTO d = new PointAddDTO();
        d.setPoints(points);
        d.setRemark(remark);
        return d;
    }

    private int balance(Student s) {
        return studentMapper.selectById(s.getId()).getPointCount();
    }

    @Test
    void deductReducesBalanceAndWritesLog() {
        Student s = insertStudent("扣减积分学员", 10, null);
        pointService.addManual(manager(), s.getId(), dto(50, null));

        PointResultVO r = pointService.deductManual(manager(), s.getId(), dto(20, "兑换礼品"));

        assertEquals(-20, r.getDelta());
        assertEquals(50, r.getBefore());
        assertEquals(30, r.getAfter());
        assertEquals(30, balance(s));
        PointLog log = pointLogMapper.selectList(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<PointLog>()
                        .eq(PointLog::getType, PointLog.TYPE_MANUAL_DEDUCT)).get(0);
        assertEquals(-20, log.getDelta());
        assertEquals(50, log.getBeforeCount());
        assertEquals(30, log.getAfterCount());
        assertEquals("兑换礼品", log.getRemark());
        assertEquals(Long.valueOf(999L), log.getOperatorId());
        assertTrue(logMapper.selectList(null).stream().anyMatch(l -> "POINT_DEDUCT".equals(l.getAction())),
                "扣减记入操作日志");
    }

    @Test
    void deductBeyondBalanceRejected() {
        Student s = insertStudent("余额不足学员", 10, null);
        pointService.addManual(manager(), s.getId(), dto(30, null));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> pointService.deductManual(manager(), s.getId(), dto(31, null)));

        assertTrue(ex.getMessage().contains("余额不足"));
        assertEquals(30, balance(s), "余额不为负");
        assertEquals(1, pointLogMapper.selectCount(null), "被拒绝的扣减不写流水");

        // 扣到 0 是允许的
        pointService.deductManual(manager(), s.getId(), dto(30, null));
        assertEquals(0, balance(s));
    }

    @Test
    void deductScopedToOwnStudentsForCoach() {
        Coach a = insertCoach("积分甲教练");
        Coach b = insertCoach("积分乙教练");
        Student mine = insertStudent("甲的学员", 10, a.getId());
        Student others = insertStudent("乙的学员", 10, b.getId());
        LoginUser coachA = coach(a.getId());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> pointService.deductManual(coachA, others.getId(), dto(10, null)));
        assertEquals(403, ex.getCode());

        pointService.addManual(coachA, mine.getId(), dto(10, null));
        pointService.deductManual(coachA, mine.getId(), dto(4, null));
        assertEquals(6, balance(mine));

        // 学员不能扣减
        assertEquals(403, assertThrows(BusinessException.class,
                () -> pointService.deductManual(studentUser(mine.getId()), mine.getId(), dto(1, null))).getCode());
    }

    @Test
    void pointsPageSortedByNameAndScoped() {
        Coach a = insertCoach("栏目甲教练");
        Coach b = insertCoach("栏目乙教练");
        Student chen = insertStudent("陈一", 10, a.getId());
        Student wang = insertStudent("王二", 10, a.getId());
        insertStudent("李三", 10, b.getId());
        pointService.addManual(manager(), wang.getId(), dto(7, null));

        PageParam all = new PageParam();
        var page = pointService.pageStudents(null, null, all, manager());
        assertEquals(3, page.getTotal());
        assertEquals(List.of("陈一", "李三", "王二"),
                page.getList().stream().map(PointStudentVO::getName).toList(), "按姓名（拼音）排序");

        PageParam small = new PageParam();
        small.setPageSize(2);
        small.setPageNum(2);
        assertEquals(1, pointService.pageStudents(null, null, small, manager()).getList().size());

        // 检索 + 余额
        var search = pointService.pageStudents("王", null, all, manager());
        assertEquals(1, search.getTotal());
        assertEquals(7, search.getList().get(0).getPointCount());

        // 教练只看所带学员；学员角色不可用
        var coachPage = pointService.pageStudents(null, null, all, coach(a.getId()));
        assertEquals(2, coachPage.getTotal());
        assertTrue(coachPage.getList().stream().map(PointStudentVO::getName).toList().contains("陈一"));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> pointService.pageStudents(null, null, all, studentUser(chen.getId()))).getCode());
    }
}
