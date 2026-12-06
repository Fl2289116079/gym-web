package com.gym.lesson.common;

import lombok.Data;

/** 分页请求基类（PRD 6.4：pageNum 从 1 起，pageSize 默认 20、上限 100） */
@Data
public class PageParam {

    private Integer pageNum = 1;

    private Integer pageSize = 20;

    public int safePageNum() {
        return pageNum == null || pageNum < 1 ? 1 : pageNum;
    }

    public int safePageSize() {
        if (pageSize == null || pageSize < 1) return 20;
        return Math.min(pageSize, 100);
    }
}
