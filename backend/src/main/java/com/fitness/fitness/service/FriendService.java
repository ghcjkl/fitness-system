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

    void apply(Long toUserId, Long userId);

    List<FriendRequestVO> pendingRequests(Long userId);

    long pendingCount(Long userId);

    void handleRequest(Long requestId, boolean accept, Long userId);

    /** 好友列表（含最后一条消息与未读数） */
    List<FriendVO> listFriends(Long userId);

    /** 删除好友，双向解除 */
    void deleteFriend(Long friendId, Long userId);

    /** 增量拉取与某好友的消息：lastId 为空时返回最近 50 条 */
    List<FriendMessage> messages(Long friendId, Long lastId, Long userId);

    FriendMessage sendMessage(FriendMessageDTO dto, Long userId);

    FriendMessage sendImage(Long toUserId, MultipartFile file, Long userId);

    void markRead(Long friendId, Long userId);

    long unreadCount(Long userId);
}
