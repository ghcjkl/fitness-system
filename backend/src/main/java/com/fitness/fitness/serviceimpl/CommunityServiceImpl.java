package com.fitness.fitness.serviceimpl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.Community;
import com.fitness.fitness.entity.CommunityComment;
import com.fitness.fitness.entity.CommunityLike;
import com.fitness.fitness.entity.User;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.CommunityCommentMapper;
import com.fitness.fitness.mapper.CommunityLikeMapper;
import com.fitness.fitness.mapper.CommunityMapper;
import com.fitness.fitness.mapper.UserMapper;
import com.fitness.fitness.service.CommunityService;
import com.fitness.fitness.util.UploadFileUtil;
import com.fitness.fitness.vo.CommentVO;
import com.fitness.fitness.vo.CommunityVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CommunityServiceImpl implements CommunityService {
    @Autowired
    private CommunityMapper communityMapper;
    @Autowired
    private UserMapper userMapper;
    @Autowired
    private CommunityCommentMapper commentMapper;
    @Autowired
    private CommunityLikeMapper likeMapper;
    @Autowired
    private UploadFileUtil fileUtil;

    @Override
    public void publish(String content, MultipartFile[] imgs, Long userId) {
        List<String> urls = new ArrayList<>();
        if (imgs != null) {
            if (imgs.length > 9) {
                throw new BusinessException("最多上传 9 张图片");
            }
            for (MultipartFile img : imgs) {
                if (img != null && !img.isEmpty()) {
                    try {
                        urls.add(fileUtil.uploadImg(img));
                    } catch (IOException e) {
                        throw new BusinessException("图片上传失败");
                    }
                }
            }
        }
        // 纯图片动态允许，但内容和图片都为空时不入库
        if (!StringUtils.hasText(content) && urls.isEmpty()) {
            throw new BusinessException("请输入动态内容或上传图片");
        }
        Community community = new Community();
        community.setUserId(userId);
        community.setContent(StringUtils.hasText(content) ? content.trim() : null);
        community.setImgUrl(urls.isEmpty() ? null : String.join(",", urls));
        community.setLikeCount(0);
        community.setCreateTime(LocalDateTime.now());
        communityMapper.insert(community);
    }

    @Override
    public Page<CommunityVO> pageAll(Long pageNum, Long pageSize, String keyword, Long userId) {
        var query = Wrappers.<Community>lambdaQuery();
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            // 同时支持按动态内容、发布者昵称或用户名搜索
            List<Long> matchedUserIds = userMapper.selectList(Wrappers.<User>lambdaQuery()
                            .select(User::getId)
                            .and(w -> w.like(User::getNickname, kw).or().like(User::getUsername, kw)))
                    .stream().map(User::getId).toList();
            query.and(w -> {
                w.like(Community::getContent, kw);
                if (!matchedUserIds.isEmpty()) {
                    w.or().in(Community::getUserId, matchedUserIds);
                }
            });
        }
        query.orderByDesc(Community::getCreateTime);
        Page<Community> source = communityMapper.selectPage(new Page<>(pageNum, pageSize), query);

        List<Community> records = source.getRecords();
        Set<Long> userIds = records.stream().map(Community::getUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = userIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity()));

        List<Long> dynamicIds = records.stream().map(Community::getId).toList();
        Map<Long, Long> commentCountMap = dynamicIds.isEmpty() ? Collections.emptyMap()
                : commentMapper.selectList(Wrappers.<CommunityComment>lambdaQuery()
                        .select(CommunityComment::getDynamicId)
                        .in(CommunityComment::getDynamicId, dynamicIds))
                .stream()
                .collect(Collectors.groupingBy(CommunityComment::getDynamicId, Collectors.counting()));

        // 当前用户已点赞的动态ID
        Set<Long> likedIds = new HashSet<>();
        if (userId != null && !dynamicIds.isEmpty()) {
            likedIds.addAll(likeMapper.selectList(Wrappers.<CommunityLike>lambdaQuery()
                    .select(CommunityLike::getDynamicId)
                    .eq(CommunityLike::getUserId, userId)
                    .in(CommunityLike::getDynamicId, dynamicIds))
                    .stream()
                    .map(CommunityLike::getDynamicId)
                    .toList());
        }

        List<CommunityVO> voList = records.stream().map(item -> {
            CommunityVO vo = new CommunityVO();
            BeanUtil.copyProperties(item, vo);
            User user = userMap.get(item.getUserId());
            if (user != null) {
                vo.setNickname(user.getNickname() != null && !user.getNickname().isBlank()
                        ? user.getNickname() : user.getUsername());
                vo.setAvatar(user.getAvatar());
            }
            vo.setCommentCount(commentCountMap.getOrDefault(item.getId(), 0L).intValue());
            vo.setLiked(likedIds.contains(item.getId()));
            return vo;
        }).toList();

        Page<CommunityVO> result = new Page<>(source.getCurrent(), source.getSize(), source.getTotal());
        result.setRecords(voList);
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> toggleLike(Long id, Long userId) {
        if (communityMapper.selectById(id) == null) {
            throw new BusinessException("动态不存在或已被删除");
        }
        // 已点赞则取消，未点赞则新增，保证一人一赞
        CommunityLike exist = likeMapper.selectOne(Wrappers.<CommunityLike>lambdaQuery()
                .eq(CommunityLike::getDynamicId, id)
                .eq(CommunityLike::getUserId, userId));
        boolean liked;
        if (exist != null) {
            likeMapper.deleteById(exist.getId());
            communityMapper.addLike(id, -1);
            liked = false;
        } else {
            CommunityLike like = new CommunityLike();
            like.setDynamicId(id);
            like.setUserId(userId);
            like.setCreateTime(LocalDateTime.now());
            try {
                likeMapper.insert(like);
                communityMapper.addLike(id, 1);
            } catch (DuplicateKeyException ignored) {
                // 并发重复点赞：唯一索引 uk_dynamic_user 已拦下，按已点赞返回，不再累加计数
            }
            liked = true;
        }
        Community latest = communityMapper.selectById(id);
        Map<String, Object> result = new HashMap<>();
        result.put("liked", liked);
        result.put("likeCount", latest == null || latest.getLikeCount() == null ? 0 : latest.getLikeCount());
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteMyDynamic(Long id, Long userId) {
        Community dynamic = communityMapper.selectById(id);
        if (dynamic == null || !dynamic.getUserId().equals(userId)) {
            throw new BusinessException("只能删除自己发布的动态");
        }
        communityMapper.deleteById(id);
        commentMapper.delete(Wrappers.<CommunityComment>lambdaQuery()
                .eq(CommunityComment::getDynamicId, id));
        likeMapper.delete(Wrappers.<CommunityLike>lambdaQuery()
                .eq(CommunityLike::getDynamicId, id));
    }

    @Override
    public void addComment(Long dynamicId, String content, Long userId) {
        if (communityMapper.selectById(dynamicId) == null) {
            throw new BusinessException("动态不存在或已被删除");
        }
        CommunityComment comment = new CommunityComment();
        comment.setDynamicId(dynamicId);
        comment.setUserId(userId);
        comment.setContent(content.trim());
        comment.setCreateTime(LocalDateTime.now());
        commentMapper.insert(comment);
    }

    @Override
    public Page<CommentVO> pageComments(Long dynamicId, Long pageNum, Long pageSize) {
        Page<CommunityComment> source = commentMapper.selectPage(new Page<>(pageNum, pageSize),
                Wrappers.<CommunityComment>lambdaQuery()
                        .eq(CommunityComment::getDynamicId, dynamicId)
                        .orderByDesc(CommunityComment::getCreateTime)
                        .orderByDesc(CommunityComment::getId));

        List<CommunityComment> records = source.getRecords();
        Set<Long> userIds = records.stream().map(CommunityComment::getUserId).collect(Collectors.toSet());
        Map<Long, User> userMap = userIds.isEmpty() ? Collections.emptyMap()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(User::getId, Function.identity()));

        List<CommentVO> voList = records.stream().map(item -> {
            CommentVO vo = new CommentVO();
            BeanUtil.copyProperties(item, vo);
            User user = userMap.get(item.getUserId());
            if (user != null) {
                vo.setNickname(user.getNickname() != null && !user.getNickname().isBlank()
                        ? user.getNickname() : user.getUsername());
                vo.setAvatar(user.getAvatar());
            }
            return vo;
        }).toList();

        Page<CommentVO> result = new Page<>(source.getCurrent(), source.getSize(), source.getTotal());
        result.setRecords(voList);
        return result;
    }

    @Override
    public void deleteMyComment(Long id, Long userId) {
        CommunityComment comment = commentMapper.selectById(id);
        if (comment == null || !comment.getUserId().equals(userId)) {
            throw new BusinessException("只能删除自己的评论");
        }
        commentMapper.deleteById(id);
    }
}
