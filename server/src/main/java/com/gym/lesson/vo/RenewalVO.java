package com.gym.lesson.vo;

import com.gym.lesson.entity.RenewalRecord;
import lombok.Data;

/** 续费记录行 */
@Data
public class RenewalVO {

    private Long id;
    private String renewTime;
    private String price;
    private Integer lessonCount;
    private String expireDate;
    private String remark;
    private String operatorName;

    public static RenewalVO from(RenewalRecord r) {
        RenewalVO v = new RenewalVO();
        v.setId(r.getId());
        v.setRenewTime(r.getRenewTime() == null ? null : r.getRenewTime().toString());
        v.setPrice(r.getPrice() == null ? "0.00" : r.getPrice().toPlainString());
        v.setLessonCount(r.getLessonCount());
        v.setExpireDate(r.getExpireDate() == null ? null : r.getExpireDate().toString());
        v.setRemark(r.getRemark());
        return v;
    }
}
