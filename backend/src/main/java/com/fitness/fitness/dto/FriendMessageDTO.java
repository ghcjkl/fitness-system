package com.fitness.fitness.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

// 发送好友私聊消息
@Data
public class FriendMessageDTO {
    @NotNull(message = "接收人不能为空")
    private Long toUserId;
    // text文字 / image图片
    private String type;
    // 与 friend_message.content 的 varchar(1000) 对齐
    @Size(max = 1000, message = "消息内容不能超过 1000 字")
    private String content;
    // 图片消息地址（先调图片上传接口拿到）
    private String imgUrl;
}
