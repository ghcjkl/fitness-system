package com.fitness.fitness.controller;

import com.fitness.fitness.dto.CommentDTO;
import com.fitness.fitness.service.CommunityService;
import com.fitness.fitness.vo.CommentVO;
import com.fitness.fitness.vo.CommunityVO;
import com.fitness.fitness.vo.Result;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@Validated
@RestController
@RequestMapping("/community")
public class CommunityController {

    @Autowired
    private CommunityService communityService;

    /**
     * 发布动态+上传图片（最多 9 张，逗号分隔存入 img_url）
     */
    @PostMapping("/publish")
    public Result<Void> publish(@RequestParam String content,
                                @RequestParam(required = false) MultipartFile[] imgs,
                                HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        communityService.publish(content, imgs, userId);
        return Result.success(null, "动态发布成功");
    }

    /**
     * 分页查询社区全部动态（含当前用户是否已点赞）
     */
    @GetMapping("/page")
    public Result<Page<CommunityVO>> page(@RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") Long pageNum,
                                          @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") Long pageSize,
                                          @RequestParam(required = false) String keyword,
                                          HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        Page<CommunityVO> page = communityService.pageAll(pageNum, pageSize, keyword, userId);
        return Result.success(page);
    }

    /**
     * 点赞/取消点赞
     */
    @PostMapping("/like/{id}")
    public Result<Map<String, Object>> like(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(communityService.toggleLike(id, userId));
    }

    /**
     * 发表评论
     */
    @PostMapping("/comment/{dynamicId}")
    public Result<Void> comment(@PathVariable Long dynamicId,
                                @Valid @RequestBody CommentDTO dto,
                                HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        communityService.addComment(dynamicId, dto.getContent(), userId);
        return Result.success(null, "评论成功");
    }

    /**
     * 分页查询某条动态的评论
     */
    @GetMapping("/comments")
    public Result<Page<CommentVO>> comments(@RequestParam Long dynamicId,
                                            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") Long pageNum,
                                            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") Long pageSize) {
        return Result.success(communityService.pageComments(dynamicId, pageNum, pageSize));
    }

    /**
     * 删除本人评论
     */
    @DeleteMapping("/comment/{id}")
    public Result<Void> deleteComment(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        communityService.deleteMyComment(id, userId);
        return Result.success(null, "删除成功");
    }

    /**
     * 删除本人动态
     */
    @DeleteMapping("/delete/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        communityService.deleteMyDynamic(id, userId);
        return Result.success(null, "删除成功");
    }
}