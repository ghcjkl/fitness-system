package com.fitness.fitness.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.vo.CommentVO;
import com.fitness.fitness.vo.CommunityVO;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

public interface CommunityService {
    void publish(String content, MultipartFile[] imgs, Long userId);
    /** 分页查询动态，keyword 可匹配内容或发布者昵称/用户名 */
    Page<CommunityVO> pageAll(Long pageNum, Long pageSize, String keyword, Long userId);
    /** 点赞/取消点赞，返回最新点赞状态与数量 */
    Map<String, Object> toggleLike(Long id, Long userId);
    void deleteMyDynamic(Long id, Long userId);
    /** 发表评论 */
    void addComment(Long dynamicId, String content, Long userId);
    /** 分页查询某条动态的评论 */
    Page<CommentVO> pageComments(Long dynamicId, Long pageNum, Long pageSize);
    /** 删除本人评论 */
    void deleteMyComment(Long id, Long userId);
}
