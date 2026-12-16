package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 好友私聊消息
 */
@Data
@TableName("friend_message")
public class FriendMessage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long fromUserId;
    private Long toUserId;
    // text文字 / image图片
    private String type;
    private String content;
    // 图片消息的访问地址
    private String imgUrl;
    // 0未读 1已读
    private Integer isRead;
    private LocalDateTime createTime;
}
