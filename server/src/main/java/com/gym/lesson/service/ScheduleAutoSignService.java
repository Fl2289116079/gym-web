package com.gym.lesson.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.gym.lesson.common.LessonHours;
import com.gym.lesson.entity.ConsumptionRecord;
import com.gym.lesson.entity.Notification;
import com.gym.lesson.entity.ScheduleBooking;
import com.gym.lesson.entity.ScheduleClass;
import com.gym.lesson.entity.ScheduleLeave;
import com.gym.lesson.entity.ScheduleLesson;
import com.gym.lesson.entity.ScheduleLessonStudent;
import com.gym.lesson.entity.Student;
import com.gym.lesson.mapper.ConsumptionRecordMapper;
import com.gym.lesson.mapper.ScheduleBookingMapper;
import com.gym.lesson.mapper.ScheduleClassMapper;
import com.gym.lesson.mapper.ScheduleLeaveMapper;
import com.gym.lesson.mapper.ScheduleLessonMapper;
import com.gym.lesson.mapper.ScheduleLessonStudentMapper;
import com.gym.lesson.mapper.StudentMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 下课后自动签到（v1.5.0，V5.0 需求文档）。
 *
 * 选了班的学员，每天课程结束后系统自动完成签到（按排课时长扣课时：2 小时扣 2 节、1 小时扣 1 节，
 * 半小时一档；不限次卡只记出勤，每日上课积分与手工消课同一套规则）；请假的学员不扣课时。
 * 批量消课功能保留，给没排课的学员用。
 *
 * 每分钟跑一次：找出「已经下课但还没处理」的每一节课，一节课一个事务——
 * 1) 先插课次行，(class_id, lesson_date) 唯一索引保证同一节课只处理一次（重复调用、重启后补跑都安全）；
 * 2) 按当时班里的名单逐人签到；课时不足 / 已到期的学员记为「未签到」并通知学员与教练，不影响其他人；
 * 3) 服务停机期间落下的课，重启后按日期先后补上。
 *
 * 从哪天开始找：班级的生效日期或最近一次已处理的课次之后。生效日期在排课当天已经下课时从明天起算，
 * 改时间 / 重新启用也从当天或次日起算——所以不会回头补「其实没上过」的课。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScheduleAutoSignService {

    private final ScheduleClassMapper classMapper;
    private final ScheduleLessonMapper lessonMapper;
    private final ScheduleLessonStudentMapper lessonStudentMapper;
    private final ScheduleLeaveMapper leaveMapper;
    private final ScheduleBookingMapper bookingMapper;
    private final ConsumptionRecordMapper consumptionMapper;
    private final StudentMapper studentMapper;
    private final ScheduleService scheduleService;
    private final PointService pointService;
    private final NotificationService notificationService;
    private final TransactionTemplate transactionTemplate;

    /** 定时触发开关：单元测试与本地临时环境关掉，改为直接调 signDueLessons() */
    @Value("${gym.auto-sign.enabled:true}")
    private boolean enabled;

    /** 每分钟第 20 秒执行（避开整分钟的其它任务） */
    @Scheduled(cron = "20 * * * * *")
    public void tick() {
        if (!enabled) {
            return;
        }
        try {
            int done = signDueLessons();
            if (done > 0) {
                log.info("自动签到：本次处理 {} 节课", done);
            }
        } catch (Exception e) {
            log.error("自动签到任务执行失败，下一分钟会重试", e);
        }
    }

    /** 把已下课但还没处理的课次全部签到，返回处理的课次数。可重复调用 */
    public int signDueLessons() {
        LocalDate today = LocalDate.now();
        LocalTime now = LocalTime.now();
        record Due(ScheduleClass c, LocalDate d) {
        }
        List<Due> due = new ArrayList<>();
        for (ScheduleClass c : classMapper.selectList(null)) {
            LocalDate from = c.getValidFrom() == null ? today : c.getValidFrom();
            ScheduleLesson latest = lessonMapper.selectOne(new LambdaQueryWrapper<ScheduleLesson>()
                    .eq(ScheduleLesson::getClassId, c.getId())
                    .orderByDesc(ScheduleLesson::getLessonDate)
                    .last("LIMIT 1"));
            if (latest != null && latest.getLessonDate().isAfter(from)) {
                from = latest.getLessonDate().plusDays(1);
            }
            LocalDate until = c.getValidUntil() == null || c.getValidUntil().isAfter(today) ? today : c.getValidUntil();
            for (LocalDate d = from.plusDays((c.getWeekday() - ScheduleService.weekdayOf(from) + 7) % 7);
                 !d.isAfter(until); d = d.plusWeeks(1)) {
                if (d.isEqual(today) && c.getEndTime().isAfter(now)) {
                    break;   // 今天这节还没下课
                }
                due.add(new Due(c, d));
            }
        }
        // 按日期先后处理：同一名学员落下的几节课，每日上课积分按各自的上课日期发放
        due.sort(Comparator.comparing(Due::d).thenComparing(o -> o.c().getId()));
        int done = 0;
        for (Due item : due) {
            try {
                if (Boolean.TRUE.equals(process(item.c(), item.d()))) {
                    done++;
                }
            } catch (Exception e) {
                // 一节课出错不影响别的课；这一课保持未处理，下一分钟重试
                log.error("自动签到失败：班级 {} {} {}", item.c().getId(), item.d(), e.getMessage(), e);
            }
        }
        return done;
    }

    /** 处理一节课（一个事务）。返回 false 表示这节课已经被处理过（并发或重复调用） */
    private Boolean process(ScheduleClass c, LocalDate d) {
        return transactionTemplate.execute(status -> {
            ScheduleLesson lesson = new ScheduleLesson();
            lesson.setBranchId(c.getBranchId());
            lesson.setClassId(c.getId());
            lesson.setLessonDate(d);
            lesson.setStartTime(c.getStartTime());
            lesson.setEndTime(c.getEndTime());
            lesson.setStatus(ScheduleLesson.STATUS_PENDING);
            try {
                lessonMapper.insert(lesson);
            } catch (DuplicateKeyException e) {
                return false;
            }

            String what = ScheduleService.lessonLabel(c, d) + " " + c.getProject();
            // 请假的学员：记档，不扣课时。名单按「待处理的请假」排除请假的人，所以先把请假的人记下来，
            // 下面算名单时再剔一次——请假一旦改成已处理，名单里就又会算上他，逐人结果会撞唯一索引。
            // v1.10.0（V1.10.0 需求文档）：请了假但教练当天又手动消了课的——以消课为准：不记请假、
            // 不重复扣课时，名单行直接记已签到并挂到那条手动消课记录上
            List<ScheduleLeave> leaves = scheduleService.pendingLeaves(c.getId(), d);
            Set<Long> onLeave = new HashSet<>();
            Set<Long> consumedInstead = new HashSet<>();
            Map<Long, ConsumptionRecord> manualToday = scheduleService.manualConsumedOn(
                    leaves.stream().map(ScheduleLeave::getStudentId).toList(), d);
            for (ScheduleLeave l : leaves) {
                ConsumptionRecord manual = manualToday.get(l.getStudentId());
                if (manual != null) {
                    consumedInstead.add(l.getStudentId());
                    add(lesson, l.getStudentId(), ScheduleLessonStudent.SOURCE_FIXED,
                            ScheduleLessonStudent.STATUS_SIGNED, manual.getId(), "教练已手动消课，按消课计");
                } else {
                    onLeave.add(l.getStudentId());
                    add(lesson, l.getStudentId(), ScheduleLessonStudent.SOURCE_FIXED,
                            ScheduleLessonStudent.STATUS_LEAVE, null, "已请假，不扣课时");
                }
                leaveMapper.update(null, new LambdaUpdateWrapper<ScheduleLeave>()
                        .eq(ScheduleLeave::getId, l.getId())
                        .set(ScheduleLeave::getStatus, ScheduleLeave.STATUS_DONE));
            }
            // 这一周把课约到别的班的固定学员：原班级这节课不算
            for (Long studentId : scheduleService.swappedOutStudents(c.getId(), d)) {
                add(lesson, studentId, ScheduleLessonStudent.SOURCE_FIXED,
                        ScheduleLessonStudent.STATUS_SKIPPED, null, "本周约课调整到其它班级");
            }

            List<ScheduleService.RosterEntry> roster = new ArrayList<>(scheduleService.plannedRoster(c, d));
            roster.removeIf(e -> onLeave.contains(e.studentId()) || consumedInstead.contains(e.studentId()));
            roster.sort(Comparator.comparing(ScheduleService.RosterEntry::studentId));   // 按 ID 升序加锁，与批量消课同一顺序
            List<String> failed = new ArrayList<>();
            int signed = 0;
            // v1.9.0 按课程时长扣课时（V9.0 需求文档）：2 小时的课扣 2 节、1 小时扣 1 节、1.5 小时扣 1.5 节
            BigDecimal deduct = LessonHours.ofDuration(Duration.between(c.getStartTime(), c.getEndTime()).toMinutes());
            for (ScheduleService.RosterEntry e : roster) {
                Student s = studentMapper.selectByIdForUpdate(e.studentId());
                if (s == null || (s.getIsArchived() != null && s.getIsArchived() == 1)) {
                    if (s != null) {
                        add(lesson, s.getId(), e.source(), ScheduleLessonStudent.STATUS_SKIPPED, null, "学员已归档");
                    }
                    continue;
                }
                String block = blockReason(s, d, deduct);
                if (block == null) {
                    boolean unlimited = s.hasUnlimitedCard();
                    BigDecimal before = unlimited ? BigDecimal.ZERO : LessonHours.nvl(s.getLessonCount());
                    if (unlimited || studentMapper.decrementLesson(s.getId(), deduct) == 1) {
                        ConsumptionRecord r = new ConsumptionRecord();
                        r.setStudentId(s.getId());
                        r.setBranchId(c.getBranchId() == null ? null : c.getBranchId());
                        r.setCoachId(c.getCoachId());
                        r.setBeforeCount(before);
                        r.setAfterCount(unlimited ? BigDecimal.ZERO : before.subtract(deduct));
                        r.setLessonCount(unlimited ? BigDecimal.ZERO : deduct);
                        r.setLessonType(s.getLessonType());
                        r.setProject(c.getProject());
                        r.setSource(ConsumptionRecord.SOURCE_AUTO);
                        r.setScheduleLessonId(lesson.getId());
                        consumptionMapper.insert(r);
                        // 每日上课积分按这节课的上课日期发：补跑历史课次时不会把发放日记到今天
                        pointService.awardDaily(s, r.getId(), d, null);
                        add(lesson, s.getId(), e.source(), ScheduleLessonStudent.STATUS_SIGNED, r.getId(), null);
                        signed++;
                        notificationService.toStudent(s.getId(), Notification.TYPE_AUTO_SIGNED, "自动签到",
                                what + " 已自动签到" + (unlimited ? "" : "，剩余课时 " + LessonHours.fmt(before.subtract(deduct))),
                                "/h5/records");
                        continue;
                    }
                    block = "课时扣减失败";
                }
                add(lesson, s.getId(), e.source(), ScheduleLessonStudent.STATUS_SKIPPED, null, block);
                failed.add(s.getName() + "（" + block + "）");
                notificationService.toStudent(s.getId(), Notification.TYPE_AUTO_SIGN_FAILED, "未能自动签到",
                        what + " " + block + (s.hasUnlimitedCard() ? "" : "，请联系教练或前台续费"), "/h5/home");
            }

            lesson.setStatus(ScheduleLesson.STATUS_DONE);
            lesson.setProcessedAt(LocalDateTime.now());
            lessonMapper.updateById(lesson);
            // 约课收尾：约上的已上课；候补到下课也没补进的作废
            bookingMapper.update(null, new LambdaUpdateWrapper<ScheduleBooking>()
                    .eq(ScheduleBooking::getToClassId, c.getId())
                    .eq(ScheduleBooking::getLessonDate, d)
                    .eq(ScheduleBooking::getStatus, ScheduleBooking.STATUS_BOOKED)
                    .set(ScheduleBooking::getStatus, ScheduleBooking.STATUS_DONE));
            bookingMapper.update(null, new LambdaUpdateWrapper<ScheduleBooking>()
                    .eq(ScheduleBooking::getToClassId, c.getId())
                    .eq(ScheduleBooking::getLessonDate, d)
                    .eq(ScheduleBooking::getStatus, ScheduleBooking.STATUS_WAITING)
                    .set(ScheduleBooking::getStatus, ScheduleBooking.STATUS_CANCELLED));

            if (!failed.isEmpty()) {
                notificationService.toCoach(c.getCoachId(), Notification.TYPE_AUTO_SIGN_FAILED, "有学员未能自动签到",
                        what + "：" + String.join("、", failed), "/schedule/class/" + c.getId() + "?date=" + d);
            }
            log.info("自动签到：{}，签到 {} 人，未签到 {} 人", what, signed, failed.size());
            return true;
        });
    }

    /** 这名学员这节课能不能自动签到（need=本次应扣课时）；返回 null 表示可以，否则是未签到的原因 */
    private String blockReason(Student s, LocalDate d, BigDecimal need) {
        if (s.hasUnlimitedCard()) {
            return s.getExpireDate() != null && s.getExpireDate().isBefore(d) ? "课时卡已到期，未自动签到" : null;
        }
        return LessonHours.nvl(s.getLessonCount()).compareTo(need) < 0 ? "剩余课时不足，未自动签到" : null;
    }

    private void add(ScheduleLesson lesson, Long studentId, String source, String status, Long consumptionId,
                     String message) {
        ScheduleLessonStudent row = new ScheduleLessonStudent();
        row.setBranchId(lesson.getBranchId());
        row.setLessonId(lesson.getId());
        row.setClassId(lesson.getClassId());
        row.setStudentId(studentId);
        row.setLessonDate(lesson.getLessonDate());
        row.setSource(source);
        row.setStatus(status);
        row.setConsumptionId(consumptionId);
        row.setMessage(message);
        lessonStudentMapper.insert(row);
    }
}
