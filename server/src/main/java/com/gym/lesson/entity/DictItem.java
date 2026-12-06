package com.gym.lesson.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 数据字典（PROJECT 学习项目 / LESSON_TYPE 课时类型） */
@Data
@TableName("dict_item")
public class DictItem {

    public static final String TYPE_PROJECT = "PROJECT";
    public static final String TYPE_LESSON_TYPE = "LESSON_TYPE";

    @TableId(type = IdType.AUTO)
    private Long id;
    private String dictType;
    private String label;
    private Integer sort;
    private Integer status;
}
