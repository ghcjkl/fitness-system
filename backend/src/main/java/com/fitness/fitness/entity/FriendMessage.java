package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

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
    private String imgUrl;
    // 0未读 1已读
    private Integer isRead;
    private LocalDateTime createTime;
}
