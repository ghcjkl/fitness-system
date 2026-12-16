package com.fitness.fitness.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AiChatDTO {
    @NotBlank(message = "提问内容不能为空")
    private String question;

    // Dify 多轮会话 ID：首轮不传，后续把上一轮返回的 conversationId 原样带回
    private String conversationId;

    // 前端点击「清空」后首条消息置为 true，后端据此重置 Dify 会话
    private Boolean newSession;
}