package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("ai_plan_adopt")
public class AiPlanAdopt {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long planId;
    private Long userId;
    // 采纳日期，与 planId 组成唯一约束
    private LocalDate recordDate;
    private LocalDateTime createTime;
}
