package com.fitness.fitness.service;

import com.fitness.fitness.dto.FriendMessageDTO;
import com.fitness.fitness.entity.FriendMessage;
import com.fitness.fitness.vo.FriendRequestVO;
import com.fitness.fitness.vo.FriendUserVO;
import com.fitness.fitness.vo.FriendVO;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface FriendService {
    /** 按用户名/昵称搜索用户，并标记与当前用户的关系 */
    List<FriendUserVO> searchUsers(String keyword, Long userId);

    /** 发送好友申请 */
    void apply(Long toUserId, Long userId);

    /** 我收到的待处理申请 */
    List<FriendRequestVO> pendingRequests(Long userId);

    /** 待处理申请数量 */
    long pendingCount(Long userId);

    /** 同意或拒绝申请 */
    void handleRequest(Long requestId, boolean accept, Long userId);

    /** 好友列表（含最后一条消息与未读数） */
    List<FriendVO> listFriends(Long userId);

    /** 删除好友，双向解除 */
    void deleteFriend(Long friendId, Long userId);

    /** 增量拉取与某好友的消息：lastId 为空时返回最近 50 条 */
    List<FriendMessage> messages(Long friendId, Long lastId, Long userId);

    /** 发送文字/图片消息 */
    FriendMessage sendMessage(FriendMessageDTO dto, Long userId);

    /** 上传图片并发送图片消息 */
    FriendMessage sendImage(Long toUserId, MultipartFile file, Long userId);

    /** 把某好友发给我的消息全部标记已读 */
    void markRead(Long friendId, Long userId);

    /** 全部未读私信数量 */
    long unreadCount(Long userId);
}
