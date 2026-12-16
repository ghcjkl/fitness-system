package com.fitness.fitness.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.News;

import java.util.List;

public interface NewsService {

    /**
     * 首页随机已发布资讯
     */
    List<News> random(int limit);

    /**
     * 管理端分页查询
     */
    Page<News> page(long pageNum, long pageSize, String keyword, Integer status);

    /**
     * 资讯详情
     */
    News detail(Long id);

    /**
     * 新增资讯
     */
    void create(News news);

    /**
     * 修改资讯
     */
    void update(Long id, News news);

    /**
     * 删除资讯
     */
    void delete(Long id);
}
