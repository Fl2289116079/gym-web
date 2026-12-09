package com.gym.lesson.vo;

import lombok.Data;

/** 超管删除账号的结果（v1.4.0）：前端据此提示释放了多少学员、取消了几节课 */
@Data
public class AccountDeleteResultVO {

    private Long userId;
    /** 删除前的登录名（手机号 / 姓名）；库内该行已改写登录名以腾出给后续新建 */
    private String username;
    private String realName;
    private String role;
    /** 教练账号：被释放归属的学员数 */
    private int releasedStudents;
    /** 教练账号：释放后没有任何教练的学员数（页面上标蓝色「未设置所属教练」） */
    private int noCoachStudents;
    /** 教练账号：随删除取消的排课节数（今日及之后） */
    private int cancelledSchedules;
}
