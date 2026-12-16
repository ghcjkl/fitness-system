package com.fitness.fitness.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 好友申请
 */
@Data
@TableName("friend_request")
public class FriendRequest {
    @TableId(type = IdType.AUTO)
    private Long id;
    // 申请人
    private Long fromUserId;
    // 接收人
    private Long toUserId;
    // 0待处理 1已同意 2已拒绝
    private Integer status;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
