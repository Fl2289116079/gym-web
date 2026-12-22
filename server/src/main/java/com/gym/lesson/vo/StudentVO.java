package com.gym.lesson.vo;

import java.math.BigDecimal;

import com.gym.lesson.entity.Student;
import lombok.Data;

import java.util.List;

/** 学员行（含三档预警标记，PRD 4.3） */
@Data
public class StudentVO {

    private Long id;
    /** 所属分馆（v1.5.0：数据按分馆隔离，超管看全部时据此显示分馆来源） */
    private Long branchId;
    private String name;
    private String birthDate;
    private String parentPhone;
    /** 学员卡号（v1.6.0，选填） */
    private String cardNo;
    /** 性别：男/女（v1.6.0，选填；未填写为空） */
    private String gender;
    /** 学员端登录账号（=姓名，重名时带序号）；未开通时为空 */
    private String accountName;
    private String project;
    /** 剩余课时；不限次学员恒为 0，前端按 unlimited 显示「不限次」 */
    private BigDecimal lessonCount;
    /** 不限次卡（半年卡）：true=签到不扣课时，课时处只看到期时间 */
    private Boolean unlimited;
    /** 积分余额（PRD FR-15） */
    private Integer pointCount;
    private String expireDate;
    private String lessonType;
    private String registrationPrice;
    /** 主教练 ID（所属教练里最早指派的一位；没有教练时为空）。多教练见 coachIds */
    private Long coachId;
    /** 所属教练姓名（v1.4.0 起可有多名，顿号拼接）；没有教练时为空 */
    private String coachName;
    /** 所属教练 ID 集合（v1.4.0，按指派先后）；为空表示未设置所属教练 */
    private List<Long> coachIds;
    /** 是否未设置所属教练：教练账号被删除后释放出来的学员，各端列表标蓝色（v1.4.0） */
    private Boolean noCoach;
    private String remark;
    private String createdAt;
    private String updatedAt;
    /** 学员端账号状态：null=未开通，1=启用，0=停用（以 sys_user 的学员账号为准） */
    private Integer accountStatus;
    /** 固定班级（v1.5.0「课程时间」）：学员每周固定上的班；为空表示还没选班 */
    private List<StudentClassVO> classes;

    // 三档预警（前端着色规则见 PRD 4.3）
    private Boolean lowLesson;
    private Boolean nearExpire;
    private Boolean expired;
    private Long daysToExpire;

    public static StudentVO from(Student s, String coachName,
                                 int lowLessonThreshold, int nearExpireDays) {
        return from(s, coachName, null, lowLessonThreshold, nearExpireDays);
    }

    /** @param coachIds 所属教练 ID 集合；传 null 时按「没有多教练信息」处理，只保留主教练 */
    public static StudentVO from(Student s, String coachName, List<Long> coachIds,
                                 int lowLessonThreshold, int nearExpireDays) {
        StudentVO v = new StudentVO();
        v.setId(s.getId());
        v.setBranchId(s.getBranchId());
        v.setName(s.getName());
        v.setBirthDate(s.getBirthDate() == null ? null : s.getBirthDate().toString());
        v.setParentPhone(s.getParentPhone());
        v.setCardNo(s.getCardNo());
        v.setGender(s.getGender());
        v.setProject(s.getProject());
        v.setLessonCount(s.getLessonCount());
        v.setUnlimited(s.hasUnlimitedCard());
        v.setPointCount(s.getPointCount() == null ? 0 : s.getPointCount());
        v.setExpireDate(s.getExpireDate() == null ? null : s.getExpireDate().toString());
        v.setLessonType(s.getLessonType());
        v.setRegistrationPrice(s.getRegistrationPrice() == null
                ? "0.00" : s.getRegistrationPrice().toPlainString());
        v.setCoachId(s.getCoachId());
        v.setCoachName(coachName);
        v.setCoachIds(coachIds);
        v.setNoCoach(coachIds != null && coachIds.isEmpty());
        v.setRemark(s.getRemark());
        v.setCreatedAt(s.getCreatedAt() == null ? null : s.getCreatedAt().toString());
        v.setUpdatedAt(s.getUpdatedAt() == null ? null : s.getUpdatedAt().toString());

        // 不限次学员没有「课时少」这一档：课时余额不参与预警，只看到期时间
        com.gym.lesson.common.AlertUtil.Alerts a = com.gym.lesson.common.AlertUtil.of(
                s.getLessonCount(), s.getExpireDate(), lowLessonThreshold, nearExpireDays, s.hasUnlimitedCard());
        v.setLowLesson(a.lowLesson);
        v.setNearExpire(a.nearExpire);
        v.setExpired(a.expired);
        v.setDaysToExpire(a.daysToExpire);
        return v;
    }
}
