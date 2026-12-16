package com.fitness.fitness.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 发送好友私聊消息
 */
@Data
public class FriendMessageDTO {
    @NotNull(message = "接收人不能为空")
    private Long toUserId;
    // text文字 / image图片
    private String type;
    private String content;
    // 图片消息地址（先调图片上传接口拿到）
    private String imgUrl;
}
