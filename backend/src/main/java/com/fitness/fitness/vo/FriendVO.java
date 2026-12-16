package com.fitness.fitness.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 好友/会话列表项
 */
@Data
public class FriendVO {
    private Long userId;
    private String username;
    private String nickname;
    private String avatar;
    // 最后一条消息的展示文本，图片消息显示 [图片]
    private String lastMessage;
    private LocalDateTime lastTime;
    // 该好友发给我的未读消息数
    private Integer unreadCount;
}
