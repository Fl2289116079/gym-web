package com.gym.lesson.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * 学员新增/编辑表单（必填项与 PRD 4.3 字段表一致）。
 * v1.2.0：所属教练必填；新增「不限次卡」——勾选后不填课时数量，签到只记出勤；
 * 学员账号不再手工录入，新增学员时自动开通（账号=姓名，初始密码 123）。
 */
@Data
public class StudentUpsertDTO {

    @NotBlank(message = "姓名不能为空")
    private String name;

    /** 出生年月（选填）：页面已不录入（PRD V1.2 / 4.3 注）；编辑时不传则保留库内原值 */
    private LocalDate birthDate;

    @NotBlank(message = "家长联系方式不能为空")
    private String parentPhone;

    /** 学员卡号（v1.6.0，选填；旧系统迁移来的实体卡号） */
    private String cardNo;

    /** 性别（v1.6.0，选填）：男 / 女 */
    private String gender;

    @NotBlank(message = "学习项目不能为空")
    private String project;

    /** 课时数量：普通课时卡必填（≥0，0.5 步进）；不限次卡忽略（服务层按卡类型校验） */
    @DecimalMin(value = "0", message = "课时数量不能为负数")
    @Digits(integer = 4, fraction = 1, message = "课时数量最多一位小数")
    private BigDecimal lessonCount;

    /** 是否不限次卡（半年卡）：缺省 false */
    private Boolean unlimited;

    @NotNull(message = "报名价格不能为空")
    @DecimalMin(value = "0", message = "报名价格不能为负数")
    private BigDecimal registrationPrice;

    @NotNull(message = "到期时间不能为空")
    private LocalDate expireDate;

    @NotBlank(message = "课时类型不能为空")
    private String lessonType;

    /**
     * 所属教练（必填；服务层按最终生效的教练校验是否存在且在职）。
     * 教练本人新增学员时不传——服务端固定为本人，所以这里不加 @NotNull。
     * v1.4.0 起一名学员可归属多名教练：新页面传 coachIds；这个单值字段保留给旧页面与存量调用，
     * 两者都传时以 coachIds 为准。
     */
    private Long coachId;

    /** 所属教练集合（v1.4.0，按传入顺序，第一位为主教练）；为空时退回取 coachId */
    private List<Long> coachIds;

    private String remark;

    /**
     * 固定班级 ID（v1.5.0「课程时间」）：可选，按周课表选班，加入后每周按课表上课、下课后自动签到。
     * 不传表示不改班级；传空数组表示不在任何班级。
     */
    private List<Long> classIds;

    /**
     * 最终生效的所属教练 ID（去重、保序）。教练本人新增时不取这里的值。
     * 兼容两种传法：只传 coachId（旧页面）或传 coachIds（多选）。
     */
    public List<Long> resolveCoachIds() {
        if (coachIds != null) {
            List<Long> ids = coachIds.stream().filter(Objects::nonNull).distinct().toList();
            if (!ids.isEmpty()) {
                return ids;
            }
        }
        return coachId == null ? List.of() : List.of(coachId);
    }

    public boolean hasUnlimitedCard() {
        return Boolean.TRUE.equals(unlimited);
    }
}
