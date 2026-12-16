package com.fitness.fitness.serviceimpl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.News;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.NewsMapper;
import com.fitness.fitness.service.NewsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class NewsServiceImpl implements NewsService {

    @Autowired
    private NewsMapper newsMapper;

    @Override
    public List<News> random(int limit) {
        int size = Math.min(Math.max(limit, 1), 10);
        return newsMapper.selectList(Wrappers.<News>lambdaQuery()
                .eq(News::getStatus, 1)
                .last("ORDER BY RAND() LIMIT " + size));
    }

    @Override
    public Page<News> page(long pageNum, long pageSize, String keyword, Integer status) {
        var query = Wrappers.<News>lambdaQuery();
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            query.and(w -> w.like(News::getTitle, kw)
                    .or().like(News::getSummary, kw)
                    .or().like(News::getSource, kw));
        }
        query.eq(status != null, News::getStatus, status);
        query.orderByDesc(News::getPublishTime).orderByDesc(News::getId);
        return newsMapper.selectPage(new Page<>(pageNum, pageSize), query);
    }

    @Override
    public News detail(Long id) {
        News news = newsMapper.selectById(id);
        if (news == null) {
            throw new BusinessException("资讯不存在");
        }
        return news;
    }

    @Override
    public void create(News news) {
        String title = requireText(news.getTitle(), "标题不能为空");
        String content = requireText(news.getContent(), "正文不能为空");
        LocalDateTime now = LocalDateTime.now();

        news.setTitle(title);
        news.setContent(content);
        news.setSummary(buildSummary(news.getSummary(), content));
        news.setSource(StringUtils.hasText(news.getSource()) ? news.getSource().trim() : "系统资讯");
        news.setStatus(news.getStatus() == null ? 1 : news.getStatus());
        news.setPublishTime(news.getPublishTime() == null ? now : news.getPublishTime());
        news.setCreateTime(now);
        news.setUpdateTime(now);
        newsMapper.insert(news);
    }

    @Override
    public void update(Long id, News news) {
        News exists = detail(id);
        exists.setTitle(requireText(news.getTitle(), "标题不能为空"));
        exists.setContent(requireText(news.getContent(), "正文不能为空"));
        exists.setSummary(buildSummary(news.getSummary(), exists.getContent()));
        if (StringUtils.hasText(news.getSource())) {
            exists.setSource(news.getSource().trim());
        }
        if (news.getStatus() != null) {
            exists.setStatus(news.getStatus());
        }
        if (news.getPublishTime() != null) {
            exists.setPublishTime(news.getPublishTime());
        }
        exists.setCover(news.getCover() == null ? exists.getCover() : news.getCover().trim());
        exists.setUpdateTime(LocalDateTime.now());
        newsMapper.updateById(exists);
    }

    @Override
    public void delete(Long id) {
        detail(id);
        newsMapper.deleteById(id);
    }

    private String requireText(String value, String message) {
        if (!StringUtils.hasText(value)) {
            throw new BusinessException(message);
        }
        return value.trim();
    }

    /**
     * 未填摘要时从正文首段截取
     */
    private String buildSummary(String summary, String content) {
        if (StringUtils.hasText(summary)) {
            String s = summary.trim();
            return s.length() > 255 ? s.substring(0, 255) : s;
        }
        String firstLine = content.split("\\r?\\n")[0].trim();
        return firstLine.length() > 120 ? firstLine.substring(0, 120) : firstLine;
    }
}
