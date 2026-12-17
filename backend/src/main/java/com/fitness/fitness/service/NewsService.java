package com.fitness.fitness.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.News;

import java.util.List;

public interface NewsService {

    List<News> random(int limit);

    Page<News> page(long pageNum, long pageSize, String keyword, Integer status);

    News detail(Long id);

    void create(News news);

    void update(Long id, News news);

    void delete(Long id);
}
