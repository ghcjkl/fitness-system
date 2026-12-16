package com.fitness.fitness.service;

import com.fitness.fitness.dto.AiChatDTO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;
import java.util.Map;

public interface AiChatService {
    Map<String, Object> chat(AiChatDTO dto, Long userId);

    /** 按会话归组的历史记录，每段对话包含完整的问答数组 */
    Page<Map<String, Object>> getHistory(Long pageNum, Long pageSize, Long userId);

    void deleteHistory(Long id, Long userId);

    /** 删除整段对话：sessionId 为 Dify 会话 ID，单轮记录为 solo-{id} */
    void deleteSession(String sessionId, Long userId);

    /** 批量删除整段对话 */
    void deleteSessions(List<String> sessionIds, Long userId);

    /** 清空该用户的全部问答历史 */
    void clearHistory(Long userId);
}