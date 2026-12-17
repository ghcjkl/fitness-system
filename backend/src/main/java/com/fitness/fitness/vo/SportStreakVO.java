package com.fitness.fitness.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
public class SportStreakVO {
    //当前连续打卡天数（今天未打卡则统计到昨天）
    private Integer currentStreak;
    private Integer bestStreak;
    private Integer totalDays;
    private Boolean todayDone;
    private Integer weekDone;
    //最近 7 天打卡情况
    private List<DayItem> week;
    private String reminder;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class DayItem {
        private String date;
        private String label;
        private Boolean done;
        private Boolean today;
    }
}
