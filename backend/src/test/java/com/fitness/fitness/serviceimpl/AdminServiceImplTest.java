package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.entity.Community;
import com.fitness.fitness.entity.User;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.CommunityCommentMapper;
import com.fitness.fitness.mapper.CommunityMapper;
import com.fitness.fitness.mapper.FoodMapper;
import com.fitness.fitness.mapper.MedicalReportMapper;
import com.fitness.fitness.mapper.NewsMapper;
import com.fitness.fitness.mapper.SysLogMapper;
import com.fitness.fitness.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 管理端数据概览、用户状态与动态删除测试
 */
@ExtendWith(MockitoExtension.class)
class AdminServiceImplTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private CommunityMapper communityMapper;
    @Mock
    private CommunityCommentMapper commentMapper;
    @Mock
    private SysLogMapper sysLogMapper;
    @Mock
    private FoodMapper foodMapper;
    @Mock
    private NewsMapper newsMapper;
    @Mock
    private MedicalReportMapper medicalReportMapper;
    @InjectMocks
    private AdminServiceImpl adminService;

    @Test
    void overview_returnsAllModuleCounts() {
        // 用户统计依次为：总数、正常、今日新增
        when(userMapper.selectCount(any())).thenReturn(10L, 8L, 2L);
        // 动态统计依次为：总数、今日新增
        when(communityMapper.selectCount(any())).thenReturn(5L, 1L);
        when(commentMapper.selectCount(any())).thenReturn(20L);
        when(newsMapper.selectCount(any())).thenReturn(6L);
        when(foodMapper.selectCount(any())).thenReturn(100L);
        when(medicalReportMapper.selectCount(any())).thenReturn(3L);

        Map<String, Object> data = adminService.overview();

        assertEquals(10L, data.get("totalUsers"));
        assertEquals(8L, data.get("activeUsers"));
        assertEquals(2L, data.get("todayUsers"));
        assertEquals(5L, data.get("totalPosts"));
        assertEquals(1L, data.get("todayPosts"));
        assertEquals(20L, data.get("totalComments"));
        assertEquals(6L, data.get("totalNews"));
        assertEquals(100L, data.get("totalFoods"));
        assertEquals(3L, data.get("totalReports"));
    }

    @Test
    void updateUserStatus_disableSelf_throws() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.updateUserStatus(1L, 0, 1L));
        assertEquals("不能禁用当前登录的账号", ex.getMessage());
        verifyNoInteractions(userMapper);
    }

    @Test
    void updateUserStatus_invalidStatus_throws() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.updateUserStatus(2L, 2, 1L));
        assertEquals("状态值不合法", ex.getMessage());
        verifyNoInteractions(userMapper);
    }

    @Test
    void updateUserStatus_userNotFound_throws() {
        when(userMapper.selectById(2L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.updateUserStatus(2L, 1, 1L));
        assertEquals("用户不存在", ex.getMessage());
    }

    @Test
    void updateUserStatus_disableOtherUser_updatesStatus() {
        User user = new User();
        user.setId(2L);
        user.setStatus(1);
        when(userMapper.selectById(2L)).thenReturn(user);

        adminService.updateUserStatus(2L, 0, 1L);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).updateById(captor.capture());
        assertEquals(0, captor.getValue().getStatus());
        assertNotNull(captor.getValue().getUpdateTime());
    }

    @Test
    void deleteCommunity_notFound_throws() {
        when(communityMapper.selectById(5L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> adminService.deleteCommunity(5L));
        assertEquals("动态不存在", ex.getMessage());
    }

    @Test
    void deleteCommunity_removesPostAndComments() {
        Community community = new Community();
        community.setId(5L);
        when(communityMapper.selectById(5L)).thenReturn(community);

        adminService.deleteCommunity(5L);

        verify(communityMapper).deleteById(5L);
        verify(commentMapper).delete(any());
    }
}
