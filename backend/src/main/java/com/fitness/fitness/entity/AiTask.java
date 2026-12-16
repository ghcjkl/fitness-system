package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 异步问答任务：提交后由 RabbitMQ 消费者执行，前端轮询结果
 */
@Data
@TableName("ai_task")
public class AiTask {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String question;
    // 前端带入的会话 ID（Dify 或 local-）
    private String conversationId;
    // 是否开启新会话
    private Boolean newSession;
    // PENDING / PROCESSING / DONE / FAILED
    private String status;
    // AI 返回结果 JSON
    private String resultJson;
    private String error;
    private Integer retryCount;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
