package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.entity.News;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.NewsMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 健康资讯发布、修改与查询测试
 */
@ExtendWith(MockitoExtension.class)
class NewsServiceImplTest {

    @Mock
    private NewsMapper newsMapper;
    @InjectMocks
    private NewsServiceImpl newsService;

    @Test
    void create_withoutSummary_buildsSummaryFromFirstLine() {
        News news = new News();
        news.setTitle("  测试标题  ");
        news.setContent("第一段内容\n第二段内容");

        newsService.create(news);

        ArgumentCaptor<News> captor = ArgumentCaptor.forClass(News.class);
        verify(newsMapper).insert(captor.capture());
        News saved = captor.getValue();
        assertEquals("测试标题", saved.getTitle());
        assertEquals("第一段内容", saved.getSummary());
        assertEquals("系统资讯", saved.getSource());
        assertEquals(1, saved.getStatus());
        assertNotNull(saved.getPublishTime());
        assertNotNull(saved.getCreateTime());
        assertNotNull(saved.getUpdateTime());
    }

    @Test
    void create_blankTitle_throws() {
        News news = new News();
        news.setTitle("   ");
        news.setContent("正文");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> newsService.create(news));
        assertEquals("标题不能为空", ex.getMessage());
        verifyNoInteractions(newsMapper);
    }

    @Test
    void create_blankContent_throws() {
        News news = new News();
        news.setTitle("标题");
        news.setContent("  ");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> newsService.create(news));
        assertEquals("正文不能为空", ex.getMessage());
        verifyNoInteractions(newsMapper);
    }

    @Test
    void update_keepsCoverAndStatusWhenNotProvided() {
        News exists = new News();
        exists.setId(1L);
        exists.setTitle("旧标题");
        exists.setContent("旧正文");
        exists.setCover("/upload/old.jpg");
        exists.setStatus(1);
        exists.setPublishTime(LocalDateTime.now().minusDays(1));
        when(newsMapper.selectById(1L)).thenReturn(exists);

        News input = new News();
        input.setTitle("新标题");
        input.setContent("新正文第一行\n第二行");
        input.setCover(null);
        input.setStatus(null);

        newsService.update(1L, input);

        ArgumentCaptor<News> captor = ArgumentCaptor.forClass(News.class);
        verify(newsMapper).updateById(captor.capture());
        News saved = captor.getValue();
        assertEquals("新标题", saved.getTitle());
        assertEquals("新正文第一行", saved.getSummary());
        assertEquals("/upload/old.jpg", saved.getCover());
        assertEquals(1, saved.getStatus());
    }

    @Test
    void detail_notFound_throws() {
        when(newsMapper.selectById(99L)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> newsService.detail(99L));
        assertEquals("资讯不存在", ex.getMessage());
    }
}
