package com.fitness.fitness.vo;

import lombok.Data;

/**
 * 用户搜索结果
 */
@Data
public class FriendUserVO {
    private Long userId;
    private String username;
    private String nickname;
    private String avatar;
    // 与当前用户的关系：friend已是好友 / pending已发申请 / none可添加
    private String relation;
}
