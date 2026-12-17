package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("ai_chat")
public class AiChat {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String question;
    private String answer;
    // RAG溯源引用（JSON字符串）
    private String sources;
    // 回答引擎：llm-rag-v1 / template-rag-v1 / no-evidence / dify-chatflow
    private String engine;
    // 输出验收结果（JSON）：ok、repaired、reasons、retried、fallback
    private String quality;
    // Dify 会话 ID：用于跨轮次、跨重启恢复对话
    private String difyConversationId;
    private LocalDateTime createTime;
}
