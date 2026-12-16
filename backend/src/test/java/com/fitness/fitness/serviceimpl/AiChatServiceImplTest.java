package com.fitness.fitness.serviceimpl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.dto.AiChatDTO;
import com.fitness.fitness.entity.AiChat;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.AiChatMapper;
import com.fitness.fitness.service.HealthRecordService;
import com.fitness.fitness.util.AiHttpUtil;
import com.fitness.fitness.util.DifyClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 问诊历史归组、会话删除与本地会话标识测试
 */
@ExtendWith(MockitoExtension.class)
class AiChatServiceImplTest {

    @Mock
    private AiChatMapper aiChatMapper;
    @Mock
    private AiHttpUtil aiHttpUtil;
    @Mock
    private DifyClient difyClient;
    @Mock
    private HealthRecordService healthRecordService;
    @InjectMocks
    private AiChatServiceImpl aiChatService;

    private AiChat chat(Long id, String conversationId, String question, LocalDateTime createTime) {
        AiChat chat = new AiChat();
        chat.setId(id);
        chat.setUserId(1L);
        chat.setQuestion(question);
        chat.setAnswer("回答-" + id);
        chat.setDifyConversationId(conversationId);
        chat.setCreateTime(createTime);
        return chat;
    }

    @Test
    @DisplayName("页码传 0 时按第一页返回，不抛异常")
    void getHistory_pageNumZero_fallsBackToFirstPage() {
        LocalDateTime now = LocalDateTime.now();
        when(aiChatMapper.selectList(any())).thenReturn(List.of(
                chat(1L, "conv-a", "第一个问题", now.minusMinutes(5)),
                chat(2L, "conv-b", "第二个问题", now)));

        Page<Map<String, Object>> page = aiChatService.getHistory(0L, 10L, 1L);

        assertEquals(1L, page.getCurrent());
        assertEquals(2, page.getRecords().size());
    }

    @Test
    @DisplayName("页码超出范围时返回空列表但总数仍然正确")
    void getHistory_pageNumBeyondRange_returnsEmptyRecordsWithTotal() {
        LocalDateTime now = LocalDateTime.now();
        when(aiChatMapper.selectList(any())).thenReturn(List.of(
                chat(1L, "conv-a", "问题一", now.minusMinutes(3)),
                chat(2L, "conv-b", "问题二", now.minusMinutes(2)),
                chat(3L, "conv-c", "问题三", now)));

        Page<Map<String, Object>> page = aiChatService.getHistory(999L, 10L, 1L);

        assertTrue(page.getRecords().isEmpty());
        assertEquals(3L, page.getTotal());
    }

    @Test
    @DisplayName("同一会话 ID 的多条记录合并为一个会话，rounds 等于记录数")
    void getHistory_sameConversationId_groupedIntoSingleSession() {
        LocalDateTime now = LocalDateTime.now();
        when(aiChatMapper.selectList(any())).thenReturn(List.of(
                chat(1L, "conv-a", "问一", now.minusMinutes(4)),
                chat(2L, "conv-a", "问二", now.minusMinutes(2)),
                chat(3L, "conv-a", "问三", now)));

        Page<Map<String, Object>> page = aiChatService.getHistory(1L, 10L, 1L);

        assertEquals(1, page.getRecords().size());
        Map<String, Object> session = page.getRecords().get(0);
        assertEquals("conv-a", session.get("sessionId"));
        assertEquals(3, session.get("rounds"));
        assertEquals("问一", session.get("title"));
    }

    @Test
    @DisplayName("没有会话 ID 的记录每条单独成组")
    void getHistory_withoutConversationId_eachRecordIsOwnSession() {
        LocalDateTime now = LocalDateTime.now();
        when(aiChatMapper.selectList(any())).thenReturn(List.of(
                chat(7L, null, "问一", now.minusMinutes(2)),
                chat(8L, "  ", "问二", now)));

        Page<Map<String, Object>> page = aiChatService.getHistory(1L, 10L, 1L);

        assertEquals(2, page.getRecords().size());
        assertTrue(page.getRecords().stream()
                .allMatch(item -> item.get("sessionId").toString().startsWith("solo-")));
    }

    @Test
    @DisplayName("删除非法单轮会话 ID 时抛出 BusinessException")
    void deleteSession_invalidSoloId_throwsBusinessException() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> aiChatService.deleteSession("solo-abc", 1L));
        assertTrue(ex.getMessage() != null && !ex.getMessage().isBlank());
    }

    @Test
    @DisplayName("清空会话后首次提问生成新的 local- 前缀会话 ID")
    void chat_newSession_generatesNewLocalSessionId() {
        AiChatDTO dto = new AiChatDTO();
        dto.setQuestion("今天吃什么");
        dto.setConversationId("local-old");
        dto.setNewSession(true);
        when(healthRecordService.getByUserId(1L)).thenReturn(null);
        when(aiHttpUtil.chatAi(any()))
                .thenReturn(Map.of("answer", "多吃蔬菜", "sources", List.of("doc-1")));

        Map<String, Object> result = aiChatService.chat(dto, 1L);

        String sessionId = String.valueOf(result.get("conversationId"));
        assertTrue(sessionId.startsWith("local-"));
        assertNotEquals("local-old", sessionId);
        ArgumentCaptor<AiChat> captor = ArgumentCaptor.forClass(AiChat.class);
        verify(aiChatMapper).insert(captor.capture());
        assertEquals(sessionId, captor.getValue().getDifyConversationId());
    }

    @Test
    @DisplayName("同一 local 会话继续提问时把最近问答作为 history 传给 Python")
    @SuppressWarnings("unchecked")
    void chat_localSession_passesRecentHistory() {
        AiChatDTO dto = new AiChatDTO();
        dto.setQuestion("那晚饭呢");
        dto.setConversationId("local-abc");
        AiChat previous = chat(1L, "local-abc", "早饭吃什么", LocalDateTime.now());
        when(healthRecordService.getByUserId(1L)).thenReturn(null);
        when(aiChatMapper.selectList(any())).thenReturn(List.of(previous));
        when(aiHttpUtil.chatAi(any())).thenReturn(Map.of("answer", "清淡为主"));

        aiChatService.chat(dto, 1L);

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(aiHttpUtil).chatAi(captor.capture());
        List<Map<String, Object>> history =
                (List<Map<String, Object>>) captor.getValue().get("history");
        assertEquals(2, history.size());
        assertEquals("user", history.get(0).get("role"));
        assertEquals("早饭吃什么", history.get(0).get("content"));
        assertEquals("assistant", history.get(1).get("role"));
    }
}
