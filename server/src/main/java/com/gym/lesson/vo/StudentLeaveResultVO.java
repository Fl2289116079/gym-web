package com.gym.lesson.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 消课签到处记请假的结果（v1.9.0）：学员今天可能有多节课（固定班 + 约课），
 * 每节课的处理结果按「课次：做了什么」返回——handled 记成功请假（含退回课时/积分的情况），
 * skipped 记没动的课次及原因（已请过假、约到别的班等），两个列表都可能有内容。
 */
@Data
public class StudentLeaveResultVO {

    /** 已记请假/已退回的课次说明 */
    private List<String> handled = new ArrayList<>();

    /** 未能处理的课次及原因 */
    private List<String> skipped = new ArrayList<>();
}
