package com.fitness.fitness.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class HealthRecordDTO {
    // 用户ID自动从token获取，前端不传
    @NotNull(message = "年龄不能为空")
    @Min(value = 1, message = "年龄需在 1-120 之间")
    @Max(value = 120, message = "年龄需在 1-120 之间")
    private Integer age;

    @NotNull(message = "身高不能为空")
    @DecimalMin(value = "50", message = "身高需在 50-250 cm 之间")
    @DecimalMax(value = "250", message = "身高需在 50-250 cm 之间")
    private Double height;

    @NotNull(message = "体重不能为空")
    @DecimalMin(value = "10", message = "体重需在 10-300 kg 之间")
    @DecimalMax(value = "300", message = "体重需在 10-300 kg 之间")
    private Double weight;

    // 体脂率(%)
    @DecimalMin(value = "1", message = "体脂率需在 1-70% 之间")
    @DecimalMax(value = "70", message = "体脂率需在 1-70% 之间")
    private Double bodyFat;

    // 1男 2女
    private Integer gender;

    // 基础疾病：高血压/糖尿病等
    @Size(max = 255, message = "基础疾病不能超过 255 字")
    private String disease;

    // 运动目标：减脂/增肌/塑形
    @Size(max = 255, message = "运动目标不能超过 255 字")
    private String target;

    // 饮食禁忌
    @Size(max = 255, message = "饮食禁忌不能超过 255 字")
    private String dietAvoid;

    // 过敏食材
    @Size(max = 255, message = "过敏食材不能超过 255 字")
    private String allergy;

    // 运动旧伤
    @Size(max = 255, message = "运动旧伤不能超过 255 字")
    private String oldInjury;
}