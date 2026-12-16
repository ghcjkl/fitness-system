package com.fitness.fitness.vo;

import lombok.Data;

@Data
public class CalorieCalcVO {
    private String activity;
    private Double met;
    private Integer minutes;
    private Double weight;
    private Double calorie;
    private String note;
}
