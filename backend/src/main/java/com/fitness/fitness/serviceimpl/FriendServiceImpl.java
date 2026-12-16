package com.fitness.fitness.serviceimpl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fitness.fitness.dto.FriendMessageDTO;
import com.fitness.fitness.entity.Friend;
import com.fitness.fitness.entity.FriendMessage;
import com.fitness.fitness.entity.FriendRequest;
import com.fitness.fitness.entity.User;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.FriendMapper;
import com.fitness.fitness.mapper.FriendMessageMapper;
import com.fitness.fitness.mapper.FriendRequestMapper;
import com.fitness.fitness.mapper.UserMapper;
import com.fitness.fitness.service.FriendService;
import com.fitness.fitness.util.UploadFileUtil;
import com.fitness.fitness.vo.FriendRequestVO;
import com.fitness.fitness.vo.FriendUserVO;
import com.fitness.fitness.vo.FriendVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class FriendServiceImpl implements FriendService {

    @Autowired
    private FriendMapper friendMapper;
    @Autowired
    private FriendRequestMapper requestMapper;
    @Autowired
    private FriendMessageMapper messageMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private UploadFileUtil fileUtil;

    @Override
    public List<FriendUserVO> searchUsers(String keyword, Long userId) {
        if (keyword == null || keyword.isBlank()) {
            return Collections.emptyList();
        }
        String kw = keyword.trim();
        List<User> users = userMapper.selectList(Wrappers.<User>lambdaQuery()
                .ne(User::getId, userId)
                .eq(User::getStatus, 1)
                .and(w -> w.like(User::getUsername, kw).or().like(User::getNickname, kw))
                .last("LIMIT 20"));
        if (users.isEmpty()) {
            return Collections.emptyList();
        }

        List<Long> targetIds = users.stream().map(User::getId).toList();
        // 已是好友的用户
        Set<Long> friendIds = new HashSet<>(friendMapper.selectList(Wrappers.<Friend>lambdaQuery()
                        .eq(Friend::getUserId, userId)
                        .in(Friend::getFriendId, targetIds))
                .stream().map(Friend::getFriendId).toList());
        // 存在待处理申请的双方（我发出的或对方发给我的）
        Set<Long> pendingIds = new HashSet<>();
        for (FriendRequest req : requestMapper.selectList(Wrappers.<FriendRequest>lambdaQuery()
                .eq(FriendRequest::getStatus, 0)
                .and(w -> w.and(a -> a.eq(FriendRequest::getFromUserId, userId).in(FriendRequest::getToUserId, targetIds))
                        .or(b -> b.eq(FriendRequest::getToUserId, userId).in(FriendRequest::getFromUserId, targetIds))))) {
            pendingIds.add(req.getFromUserId().equals(userId) ? req.getToUserId() : req.getFromUserId());
        }

        return users.stream().map(user -> {
            FriendUserVO vo = new FriendUserVO();
            vo.setUserId(user.getId());
            vo.setUsername(user.getUsername());
            vo.setNickname(displayName(user));
            vo.setAvatar(user.getAvatar());
            if (friendIds.contains(user.getId())) {
                vo.setRelation("friend");
            } else if (pendingIds.contains(user.getId())) {
                vo.setRelation("pending");
            } else {
                vo.setRelation("none");
            }
            return vo;
        }).toList();
    }

    @Override
    public void apply(Long toUserId, Long userId) {
        if (toUserId == null || toUserId.equals(userId)) {
            throw new BusinessException("不能添加自己为好友");
        }
        User target = userMapper.selectById(toUserId);
        if (target == null || target.getStatus() == null || target.getStatus() != 1) {
            throw new BusinessException("用户不存在或已被禁用");
        }
        if (isFriend(userId, toUserId)) {
            throw new BusinessException("你们已经是好友了");
        }
        FriendRequest sent = requestMapper.selectOne(Wrappers.<FriendRequest>lambdaQuery()
                .eq(FriendRequest::getFromUserId, userId)
                .eq(FriendRequest::getToUserId, toUserId)
                .eq(FriendRequest::getStatus, 0)
                .last("LIMIT 1"));
        if (sent != null) {
            throw new BusinessException("已发送过申请，请等待对方处理");
        }
        FriendRequest received = requestMapper.selectOne(Wrappers.<FriendRequest>lambdaQuery()
                .eq(FriendRequest::getFromUserId, toUserId)
                .eq(FriendRequest::getToUserId, userId)
                .eq(FriendRequest::getStatus, 0)
                .last("LIMIT 1"));
        if (received != null) {
            throw new BusinessException("对方已向你发送好友申请，请到好友申请中处理");
        }
        FriendRequest request = new FriendRequest();
        request.setFromUserId(userId);
        request.setToUserId(toUserId);
        request.setStatus(0);
        request.setCreateTime(LocalDateTime.now());
        requestMapper.insert(request);
    }

    @Override
    public List<FriendRequestVO> pendingRequests(Long userId) {
        List<FriendRequest> requests = requestMapper.selectList(Wrappers.<FriendRequest>lambdaQuery()
                .eq(FriendRequest::getToUserId, userId)
                .eq(FriendRequest::getStatus, 0)
                .orderByDesc(FriendRequest::getId));
        if (requests.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> fromIds = requests.stream().map(FriendRequest::getFromUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = userMapper.selectBatchIds(fromIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        return requests.stream().map(req -> {
            FriendRequestVO vo = new FriendRequestVO();
            vo.setId(req.getId());
            vo.setFromUserId(req.getFromUserId());
            vo.setCreateTime(req.getCreateTime());
            User user = userMap.get(req.getFromUserId());
            if (user != null) {
                vo.setUsername(user.getUsername());
                vo.setNickname(displayName(user));
                vo.setAvatar(user.getAvatar());
            }
            return vo;
        }).toList();
    }

    @Override
    public long pendingCount(Long userId) {
        return requestMapper.selectCount(Wrappers.<FriendRequest>lambdaQuery()
                .eq(FriendRequest::getToUserId, userId)
                .eq(FriendRequest::getStatus, 0));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void handleRequest(Long requestId, boolean accept, Long userId) {
        FriendRequest request = requestMapper.selectById(requestId);
        if (request == null || !request.getToUserId().equals(userId)) {
            throw new BusinessException("申请不存在或无权处理");
        }
        if (request.getStatus() == null || request.getStatus() != 0) {
            throw new BusinessException("该申请已处理");
        }
        request.setStatus(accept ? 1 : 2);
        request.setUpdateTime(LocalDateTime.now());
        requestMapper.updateById(request);
        if (accept) {
            addFriendPair(request.getFromUserId(), request.getToUserId());
        }
    }

    @Override
    public List<FriendVO> listFriends(Long userId) {
        List<Friend> friends = friendMapper.selectList(Wrappers.<Friend>lambdaQuery()
                .eq(Friend::getUserId, userId)
                .orderByDesc(Friend::getId));
        if (friends.isEmpty()) {
            return Collections.emptyList();
        }
        List<Long> friendIds = friends.stream().map(Friend::getFriendId).toList();
        Map<Long, User> userMap = userMapper.selectBatchIds(friendIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        // 一次取出双方最近的消息，按好友分组取最新一条
        List<FriendMessage> recent = messageMapper.selectList(Wrappers.<FriendMessage>lambdaQuery()
                .and(w -> w.and(a -> a.eq(FriendMessage::getFromUserId, userId).in(FriendMessage::getToUserId, friendIds))
                        .or(b -> b.eq(FriendMessage::getToUserId, userId).in(FriendMessage::getFromUserId, friendIds)))
                .orderByDesc(FriendMessage::getId)
                .last("LIMIT 1000"));
        Map<Long, FriendMessage> lastMsgMap = new HashMap<>();
        for (FriendMessage msg : recent) {
            Long other = msg.getFromUserId().equals(userId) ? msg.getToUserId() : msg.getFromUserId();
            lastMsgMap.putIfAbsent(other, msg);
        }

        // 每个好友发给我的未读数
        Map<Long, Long> unreadMap = messageMapper.selectList(Wrappers.<FriendMessage>lambdaQuery()
                        .eq(FriendMessage::getToUserId, userId)
                        .eq(FriendMessage::getIsRead, 0)
                        .in(FriendMessage::getFromUserId, friendIds))
                .stream()
                .collect(Collectors.groupingBy(FriendMessage::getFromUserId, Collectors.counting()));

        List<FriendVO> list = new ArrayList<>();
        for (Friend friend : friends) {
            User user = userMap.get(friend.getFriendId());
            if (user == null) {
                continue;
            }
            FriendVO vo = new FriendVO();
            vo.setUserId(user.getId());
            vo.setUsername(user.getUsername());
            vo.setNickname(displayName(user));
            vo.setAvatar(user.getAvatar());
            FriendMessage last = lastMsgMap.get(user.getId());
            vo.setLastMessage(last == null ? null : messagePreview(last));
            vo.setLastTime(last == null ? null : last.getCreateTime());
            vo.setUnreadCount(unreadMap.getOrDefault(user.getId(), 0L).intValue());
            list.add(vo);
        }
        // 最近聊过的排前面，没聊过的排后面
        list.sort(Comparator.comparing(FriendVO::getLastTime, Comparator.nullsLast(Comparator.reverseOrder())));
        return list;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteFriend(Long friendId, Long userId) {
        int removed = friendMapper.delete(Wrappers.<Friend>lambdaQuery()
                .and(w -> w.and(a -> a.eq(Friend::getUserId, userId).eq(Friend::getFriendId, friendId))
                        .or(b -> b.eq(Friend::getUserId, friendId).eq(Friend::getFriendId, userId))));
        if (removed == 0) {
            throw new BusinessException("对方不是你的好友");
        }
    }

    @Override
    public List<FriendMessage> messages(Long friendId, Long lastId, Long userId) {
        assertFriend(friendId, userId);
        List<FriendMessage> list;
        if (lastId == null || lastId <= 0) {
            list = messageMapper.selectList(Wrappers.<FriendMessage>lambdaQuery()
                    .and(w -> w.and(a -> a.eq(FriendMessage::getFromUserId, userId).eq(FriendMessage::getToUserId, friendId))
                            .or(b -> b.eq(FriendMessage::getFromUserId, friendId).eq(FriendMessage::getToUserId, userId)))
                    .orderByDesc(FriendMessage::getId)
                    .last("LIMIT 50"));
            Collections.reverse(list);
        } else {
            list = messageMapper.selectList(Wrappers.<FriendMessage>lambdaQuery()
                    .and(w -> w.and(a -> a.eq(FriendMessage::getFromUserId, userId).eq(FriendMessage::getToUserId, friendId))
                            .or(b -> b.eq(FriendMessage::getFromUserId, friendId).eq(FriendMessage::getToUserId, userId)))
                    .gt(FriendMessage::getId, lastId)
                    .orderByAsc(FriendMessage::getId)
                    .last("LIMIT 200"));
        }
        return list;
    }

    @Override
    public FriendMessage sendMessage(FriendMessageDTO dto, Long userId) {
        assertFriend(dto.getToUserId(), userId);
        String type = dto.getType() == null || dto.getType().isBlank() ? "text" : dto.getType();
        FriendMessage message = new FriendMessage();
        message.setFromUserId(userId);
        message.setToUserId(dto.getToUserId());
        message.setType(type);
        if ("image".equals(type)) {
            if (dto.getImgUrl() == null || dto.getImgUrl().isBlank()) {
                throw new BusinessException("图片地址不能为空");
            }
            message.setImgUrl(dto.getImgUrl());
        } else {
            if (dto.getContent() == null || dto.getContent().isBlank()) {
                throw new BusinessException("消息内容不能为空");
            }
            if (dto.getContent().length() > 1000) {
                throw new BusinessException("消息内容不能超过 1000 字");
            }
            message.setContent(dto.getContent().trim());
        }
        message.setIsRead(0);
        message.setCreateTime(LocalDateTime.now());
        messageMapper.insert(message);
        return message;
    }

    @Override
    public FriendMessage sendImage(Long toUserId, MultipartFile file, Long userId) {
        assertFriend(toUserId, userId);
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要发送的图片");
        }
        String contentType = file.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            throw new BusinessException("只能发送图片文件");
        }
        String url;
        try {
            url = fileUtil.uploadImg(file);
        } catch (IOException e) {
            throw new BusinessException("图片上传失败");
        }
        FriendMessage message = new FriendMessage();
        message.setFromUserId(userId);
        message.setToUserId(toUserId);
        message.setType("image");
        message.setImgUrl(url);
        message.setIsRead(0);
        message.setCreateTime(LocalDateTime.now());
        messageMapper.insert(message);
        return message;
    }

    @Override
    public void markRead(Long friendId, Long userId) {
        messageMapper.update(null, Wrappers.<FriendMessage>lambdaUpdate()
                .eq(FriendMessage::getToUserId, userId)
                .eq(FriendMessage::getFromUserId, friendId)
                .eq(FriendMessage::getIsRead, 0)
                .set(FriendMessage::getIsRead, 1));
    }

    @Override
    public long unreadCount(Long userId) {
        return messageMapper.selectCount(Wrappers.<FriendMessage>lambdaQuery()
                .eq(FriendMessage::getToUserId, userId)
                .eq(FriendMessage::getIsRead, 0));
    }

    /** 双向建立好友关系，已存在则跳过 */
    private void addFriendPair(Long a, Long b) {
        if (!isFriend(a, b)) {
            Friend one = new Friend();
            one.setUserId(a);
            one.setFriendId(b);
            one.setCreateTime(LocalDateTime.now());
            friendMapper.insert(one);
            Friend two = new Friend();
            two.setUserId(b);
            two.setFriendId(a);
            two.setCreateTime(LocalDateTime.now());
            friendMapper.insert(two);
        }
    }

    private boolean isFriend(Long userId, Long friendId) {
        return friendMapper.selectCount(Wrappers.<Friend>lambdaQuery()
                .eq(Friend::getUserId, userId)
                .eq(Friend::getFriendId, friendId)) > 0;
    }

    private void assertFriend(Long friendId, Long userId) {
        if (friendId == null || !isFriend(userId, friendId)) {
            throw new BusinessException("对方不是你的好友");
        }
    }

    private String displayName(User user) {
        return user.getNickname() != null && !user.getNickname().isBlank()
                ? user.getNickname() : user.getUsername();
    }

    private String messagePreview(FriendMessage message) {
        if ("image".equals(message.getType())) {
            return "[图片]";
        }
        return message.getContent();
    }
}
