package com.gym.lesson.common;

import lombok.Data;

import java.util.List;

/** 分页响应（PRD 6.4：{ "total": 123, "list": [ ] }） */
@Data
public class PageResult<T> {

    private long total;
    private List<T> list;

    public static <T> PageResult<T> of(long total, List<T> list) {
        PageResult<T> p = new PageResult<>();
        p.total = total;
        p.list = list;
        return p;
    }
}
