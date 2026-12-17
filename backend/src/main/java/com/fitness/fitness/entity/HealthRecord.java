package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("health_record")
public class HealthRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private Integer age;
    private Double height;
    private Double weight;
    // 体脂率(%)
    private Double bodyFat;
    private Integer gender;
    private String disease;
    // 健身目标：减脂/增肌/塑形
    private String target;
    private String dietAvoid;
    private String allergy;
    private String oldInjury;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
