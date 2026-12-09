package com.gym.lesson.vo;

import lombok.Data;

import java.util.List;

/** 系统更新日志条目（v1.3.0，仅超管可见） */
@Data
public class VersionLogVO {

    private String version;
    private String releaseDate;
    private boolean current;
    private String summary;
    private List<String> added;
    private List<String> changed;
    private List<String> fixed;
    private List<String> removed;
}
