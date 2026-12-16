package com.fitness.fitness.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收到的好友申请
 */
@Data
public class FriendRequestVO {
    private Long id;
    private Long fromUserId;
    private String username;
    private String nickname;
    private String avatar;
    private LocalDateTime createTime;
}
