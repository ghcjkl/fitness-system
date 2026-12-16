package com.fitness.fitness.controller;

import com.fitness.fitness.dto.FriendMessageDTO;
import com.fitness.fitness.entity.FriendMessage;
import com.fitness.fitness.service.FriendService;
import com.fitness.fitness.vo.FriendRequestVO;
import com.fitness.fitness.vo.FriendUserVO;
import com.fitness.fitness.vo.FriendVO;
import com.fitness.fitness.vo.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/friend")
public class FriendController {

    @Autowired
    private FriendService friendService;

    /**
     * 按用户名/昵称搜索用户，用于添加好友
     */
    @GetMapping("/search")
    public Result<List<FriendUserVO>> search(@RequestParam String keyword, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(friendService.searchUsers(keyword, userId));
    }

    /**
     * 发送好友申请
     */
    @PostMapping("/apply/{userId}")
    public Result<Void> apply(@PathVariable Long userId, HttpServletRequest request) {
        Long loginId = (Long) request.getAttribute("loginUserId");
        friendService.apply(userId, loginId);
        return Result.success(null, "好友申请已发送");
    }

    /**
     * 我收到的待处理好友申请
     */
    @GetMapping("/requests")
    public Result<List<FriendRequestVO>> requests(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(friendService.pendingRequests(userId));
    }

    /**
     * 待处理申请数量
     */
    @GetMapping("/requests/count")
    public Result<Long> requestCount(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(friendService.pendingCount(userId));
    }

    /**
     * 同意好友申请
     */
    @PostMapping("/request/{id}/accept")
    public Result<Void> accept(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        friendService.handleRequest(id, true, userId);
        return Result.success(null, "已添加为好友");
    }

    /**
     * 拒绝好友申请
     */
    @PostMapping("/request/{id}/reject")
    public Result<Void> reject(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        friendService.handleRequest(id, false, userId);
        return Result.success(null, "已拒绝");
    }

    /**
     * 好友列表（含最后消息与未读数）
     */
    @GetMapping("/list")
    public Result<List<FriendVO>> list(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(friendService.listFriends(userId));
    }

    /**
     * 删除好友（双向解除）
     */
    @DeleteMapping("/{friendId}")
    public Result<Void> delete(@PathVariable Long friendId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        friendService.deleteFriend(friendId, userId);
        return Result.success(null, "已删除好友");
    }

    /**
     * 拉取与某好友的消息，lastId 用于增量轮询
     */
    @GetMapping("/messages")
    public Result<List<FriendMessage>> messages(@RequestParam Long friendId,
                                                @RequestParam(required = false) Long lastId,
                                                HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(friendService.messages(friendId, lastId, userId));
    }

    /**
     * 发送文字消息或已上传图片的图片消息
     */
    @PostMapping("/message")
    public Result<FriendMessage> sendMessage(@Valid @RequestBody FriendMessageDTO dto, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(friendService.sendMessage(dto, userId), "发送成功");
    }

    /**
     * 上传并发送图片消息
     */
    @PostMapping("/message/image")
    public Result<FriendMessage> sendImage(@RequestParam Long toUserId,
                                           @RequestParam("file") MultipartFile file,
                                           HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(friendService.sendImage(toUserId, file, userId), "发送成功");
    }

    /**
     * 把某好友发给我的消息标记为已读
     */
    @PostMapping("/read/{friendId}")
    public Result<Void> read(@PathVariable Long friendId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        friendService.markRead(friendId, userId);
        return Result.success();
    }

    /**
     * 全部未读私信数
     */
    @GetMapping("/unread")
    public Result<Map<String, Long>> unread(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(Map.of("count", friendService.unreadCount(userId)));
    }
}
