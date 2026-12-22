package com.gym.lesson.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 周课表（v1.5.0）：行是上课时间，列是周一到周日。
 * 每行取同一个开始时间，格子放在开始时间所在的那一行（课时不一样长时也只占一行，格子里写完整起止时间）。
 */
@Data
public class TimetableVO {

    /** 这一周的周一（yyyy-MM-dd） */
    private String weekStart;
    /** 周一到周日的日期 */
    private List<String> days;
    private List<Slot> slots = new ArrayList<>();
    private List<Cell> cells = new ArrayList<>();

    @Data
    public static class Slot {
        /** 开始时间 HH:mm */
        private String startTime;
        /** 行标题：这一行的课结束时间相同时为「HH:mm–HH:mm」，否则只有开始时间 */
        private String label;
    }

    @Data
    public static class Cell {
        private Long classId;
        private Integer weekday;
        private String startTime;
        private String endTime;
        private String project;
        private Long coachId;
        private String coachName;
        /** 最高人数；空=不限人数 */
        private Integer capacity;
        /** 在册固定学员数 */
        private int studentCount;
    }
}
