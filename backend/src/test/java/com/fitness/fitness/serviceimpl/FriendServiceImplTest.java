package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.entity.Friend;
import com.fitness.fitness.entity.FriendRequest;
import com.fitness.fitness.entity.User;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.FriendMapper;
import com.fitness.fitness.mapper.FriendMessageMapper;
import com.fitness.fitness.mapper.FriendRequestMapper;
import com.fitness.fitness.mapper.UserMapper;
import com.fitness.fitness.util.UploadFileUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 好友申请校验与申请处理的业务逻辑测试
 */
@ExtendWith(MockitoExtension.class)
class FriendServiceImplTest {

    @Mock
    private FriendMapper friendMapper;
    @Mock
    private FriendRequestMapper requestMapper;
    @Mock
    private FriendMessageMapper messageMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private UploadFileUtil fileUtil;
    @InjectMocks
    private FriendServiceImpl friendService;

    private User activeUser(Long id) {
        User user = new User();
        user.setId(id);
        user.setUsername("user-" + id);
        user.setStatus(1);
        return user;
    }

    private FriendRequest request(Long id, Long fromUserId, Long toUserId, Integer status) {
        FriendRequest request = new FriendRequest();
        request.setId(id);
        request.setFromUserId(fromUserId);
        request.setToUserId(toUserId);
        request.setStatus(status);
        return request;
    }

    @Test
    @DisplayName("重复发送好友申请时抛出 BusinessException")
    void apply_alreadySent_throws() {
        when(userMapper.selectById(2L)).thenReturn(activeUser(2L));
        when(friendMapper.selectCount(any())).thenReturn(0L);
        when(requestMapper.selectOne(any())).thenReturn(request(11L, 1L, 2L, 0));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> friendService.apply(2L, 1L));

        assertEquals("已发送过申请，请等待对方处理", ex.getMessage());
        verify(requestMapper, never()).insert(any());
    }

    @Test
    @DisplayName("对方已向我发过申请时再发申请抛出 BusinessException")
    void apply_receivedPending_throws() {
        when(userMapper.selectById(2L)).thenReturn(activeUser(2L));
        when(friendMapper.selectCount(any())).thenReturn(0L);
        // 第一次查我发出的申请为空，第二次查对方发给我的申请命中
        when(requestMapper.selectOne(any())).thenReturn(null, request(12L, 2L, 1L, 0));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> friendService.apply(2L, 1L));

        assertEquals("对方已向你发送好友申请，请到好友申请中处理", ex.getMessage());
        verify(requestMapper, never()).insert(any());
    }

    @Test
    @DisplayName("处理不存在的申请时抛出 BusinessException")
    void handleRequest_notFound_throws() {
        when(requestMapper.selectById(8L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> friendService.handleRequest(8L, true, 1L));

        assertEquals("申请不存在或无权处理", ex.getMessage());
        verify(requestMapper, never()).updateById(any());
    }

    @Test
    @DisplayName("处理已同意的申请时抛出 BusinessException")
    void handleRequest_alreadyHandled_throws() {
        when(requestMapper.selectById(9L)).thenReturn(request(9L, 2L, 1L, 1));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> friendService.handleRequest(9L, true, 1L));

        assertEquals("该申请已处理", ex.getMessage());
        verify(requestMapper, never()).updateById(any());
        verify(friendMapper, never()).insert(any());
    }

    @Test
    @DisplayName("同意申请后双向插入两条好友关系")
    void handleRequest_accept_insertsFriendPair() {
        FriendRequest request = request(9L, 2L, 1L, 0);
        when(requestMapper.selectById(9L)).thenReturn(request);
        when(friendMapper.selectCount(any())).thenReturn(0L);

        friendService.handleRequest(9L, true, 1L);

        verify(requestMapper).updateById(request);
        assertEquals(1, request.getStatus());
        ArgumentCaptor<Friend> captor = ArgumentCaptor.forClass(Friend.class);
        verify(friendMapper, times(2)).insert(captor.capture());
        List<Friend> inserted = captor.getAllValues();
        assertEquals(2L, inserted.get(0).getUserId());
        assertEquals(1L, inserted.get(0).getFriendId());
        assertEquals(1L, inserted.get(1).getUserId());
        assertEquals(2L, inserted.get(1).getFriendId());
    }
}
