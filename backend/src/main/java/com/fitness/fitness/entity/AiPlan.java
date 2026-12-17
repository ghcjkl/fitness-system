package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("ai_plan")
public class AiPlan {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    // 方案类型：DIET饮食 / SPORT运动
    private String planType;
    private String content;
    // 结构化方案（JSON）：Python 返回的 plan 字段，采纳时直接按结构写记录
    private String planJson;
    // RAG溯源引用（JSON字符串）
    private String sources;
    // 方案引擎：llm-json-v1 / template-plan-v1
    private String engine;
    private LocalDateTime createTime;
    // 今天是否已采纳（非表字段）
    @TableField(exist = false)
    private Boolean adoptedToday;
}
