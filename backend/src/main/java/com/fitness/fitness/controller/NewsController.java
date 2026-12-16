package com.fitness.fitness.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.News;
import com.fitness.fitness.service.NewsService;
import com.fitness.fitness.vo.Result;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 资讯公开接口（首页展示）
 */
@Validated
@RestController
@RequestMapping("/news")
public class NewsController {

    @Autowired
    private NewsService newsService;

    /**
     * 首页随机资讯（每次刷新都会重新抽取）
     */
    @GetMapping("/random")
    public Result<List<News>> random(@RequestParam(defaultValue = "4") Integer limit) {
        return Result.success(newsService.random(limit == null ? 4 : limit));
    }

    /**
     * 资讯列表：仅返回已发布内容，支持标题/摘要/来源关键词搜索
     */
    @GetMapping("/page")
    public Result<Page<News>> page(@RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") Long pageNum,
                                   @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") Long pageSize,
                                   @RequestParam(required = false) String keyword) {
        return Result.success(newsService.page(pageNum, pageSize, keyword, 1));
    }

    /**
     * 资讯详情
     */
    @GetMapping("/{id}")
    public Result<News> detail(@PathVariable Long id) {
        return Result.success(newsService.detail(id));
    }
}
