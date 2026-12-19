package com.gym.lesson.vo;

import java.math.BigDecimal;

import com.gym.lesson.entity.RenewalRecord;
import lombok.Data;

/** 续费记录行 */
@Data
public class RenewalVO {

    private Long id;
    private String renewTime;
    private String price;
    private BigDecimal lessonCount;
    /** 续费时选择的卡类型（v1.3.0）：true=不限次 false=限次，旧记录为空 */
    private Boolean unlimited;
    private String expireDate;
    private String remark;
    private String operatorName;

    public static RenewalVO from(RenewalRecord r) {
        RenewalVO v = new RenewalVO();
        v.setId(r.getId());
        v.setRenewTime(r.getRenewTime() == null ? null : r.getRenewTime().toString());
        v.setPrice(r.getPrice() == null ? "0.00" : r.getPrice().toPlainString());
        v.setLessonCount(r.getLessonCount());
        v.setUnlimited(r.getUnlimited() == null ? null : r.getUnlimited() == 1);
        v.setExpireDate(r.getExpireDate() == null ? null : r.getExpireDate().toString());
        v.setRemark(r.getRemark());
        return v;
    }
}
