package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.entity.Community;
import com.fitness.fitness.entity.CommunityLike;
import com.fitness.fitness.mapper.CommunityCommentMapper;
import com.fitness.fitness.mapper.CommunityLikeMapper;
import com.fitness.fitness.mapper.CommunityMapper;
import com.fitness.fitness.mapper.UserMapper;
import com.fitness.fitness.util.UploadFileUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 动态点赞与取消点赞的业务逻辑测试
 */
@ExtendWith(MockitoExtension.class)
class CommunityServiceImplTest {

    @Mock
    private CommunityMapper communityMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private CommunityCommentMapper commentMapper;
    @Mock
    private CommunityLikeMapper likeMapper;
    @Mock
    private UploadFileUtil fileUtil;
    @InjectMocks
    private CommunityServiceImpl communityService;

    private Community community(int likeCount) {
        Community community = new Community();
        community.setId(5L);
        community.setUserId(9L);
        community.setLikeCount(likeCount);
        return community;
    }

    @Test
    @DisplayName("未点赞时写入点赞记录并把点赞数加一")
    void toggleLike_notLiked_insertsLikeAndAddsCount() {
        when(communityMapper.selectById(5L)).thenReturn(community(3));
        when(likeMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> result = communityService.toggleLike(5L, 1L);

        verify(likeMapper).insert(any(CommunityLike.class));
        verify(communityMapper).addLike(5L, 1);
        assertEquals(true, result.get("liked"));
        assertEquals(3, result.get("likeCount"));
    }

    @Test
    @DisplayName("已点赞时删除点赞记录并把点赞数减一")
    void toggleLike_liked_deletesLikeAndSubtractsCount() {
        when(communityMapper.selectById(5L)).thenReturn(community(3));
        CommunityLike exist = new CommunityLike();
        exist.setId(77L);
        exist.setDynamicId(5L);
        exist.setUserId(1L);
        when(likeMapper.selectOne(any())).thenReturn(exist);

        Map<String, Object> result = communityService.toggleLike(5L, 1L);

        verify(likeMapper).deleteById(77L);
        verify(communityMapper).addLike(5L, -1);
        verify(likeMapper, never()).insert(any(CommunityLike.class));
        assertEquals(false, result.get("liked"));
    }

    @Test
    @DisplayName("并发重复点赞撞唯一索引时按已点赞返回且不再累加计数")
    void toggleLike_duplicateKey_stillReturnsLikedWithoutAddCount() {
        when(communityMapper.selectById(5L)).thenReturn(community(3));
        when(likeMapper.selectOne(any())).thenReturn(null);
        doThrow(new DuplicateKeyException("uk_dynamic_user"))
                .when(likeMapper).insert(any(CommunityLike.class));

        Map<String, Object> result = communityService.toggleLike(5L, 1L);

        assertEquals(true, result.get("liked"));
        verify(communityMapper, never()).addLike(any(), anyInt());
    }
}
