package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 体检报告 AI 解读历史
 */
@Data
@TableName("report_analysis")
public class ReportAnalysis {
    @TableId(type = IdType.AUTO)
    private Long id;
    // 所属用户id
    private Long userId;
    // 关联的体检报告id
    private Long reportId;
    // 报告文件名
    private String reportName;
    // AI 解读内容
    private String content;
    private LocalDateTime createTime;
}
