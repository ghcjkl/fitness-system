package com.fitness.fitness.serviceimpl;

import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.dto.AiChatDTO;
import com.fitness.fitness.entity.AiChat;
import com.fitness.fitness.entity.HealthRecord;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.AiChatMapper;
import com.fitness.fitness.service.AiChatService;
import com.fitness.fitness.service.HealthRecordService;
import com.fitness.fitness.util.AiHttpUtil;
import com.fitness.fitness.util.DifyClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class AiChatServiceImpl implements AiChatService {
    @Autowired
    private AiChatMapper aiChatMapper;
    @Autowired
    private AiHttpUtil aiHttpUtil;
    @Autowired
    private DifyClient difyClient;
    @Autowired
    private HealthRecordService healthRecordService;

    @Value("${fitness.ai.provider:local}")
    private String aiProvider;

    @Override
    public Map<String, Object> chat(AiChatDTO dto, Long userId) {
        HealthRecord record = healthRecordService.getByUserId(userId);

        // Dify 工作流：多轮澄清 + 前置检索 + 生成；未配置或调用失败时回退本地 RAG
        if ("dify".equalsIgnoreCase(aiProvider) && difyClient.isConfigured()) {
            try {
                // Dify 不直接调 HTTP 检索，改由 Java 先取上下文再作为 inputs 传入
                String context = "";
                try {
                    Map<String, Object> retrieved = aiHttpUtil.retrieve(dto.getQuestion());
                    if (retrieved != null && retrieved.get("context") != null) {
                        context = retrieved.get("context").toString();
                    }
                } catch (Exception e) {
                    log.warn("Dify 前置检索失败，使用空上下文: {}", e.getMessage());
                }
                Map<String, Object> difyResult = difyClient.chat(dto.getQuestion(), record, context,
                        resolveConversationId(dto.getConversationId(), dto.getNewSession(), userId), userId);
                Object answerObj = difyResult == null ? null : difyResult.get("answer");
                if (answerObj != null && !answerObj.toString().isBlank()) {
                    String answer = answerObj.toString();
                    String conversationId = difyResult.get("conversation_id") == null
                            ? "" : difyResult.get("conversation_id").toString();
                    saveChat(userId, dto.getQuestion(), answer, null, conversationId);
                    Map<String, Object> result = new HashMap<>();
                    result.put("answer", answer);
                    result.put("sources", Collections.emptyList());
                    result.put("engine", "dify-chatflow");
                    result.put("conversationId", conversationId);
                    return result;
                }
                log.warn("Dify 返回空 answer，回退本地 RAG");
            } catch (Exception e) {
                log.warn("Dify 调用失败，回退本地 RAG: {}", e.getMessage());
            }
        }

        // 本地 RAG：用户提问 + 用户健康档案
        Map<String, Object> param = new HashMap<>();
        param.put("question", dto.getQuestion());
        param.put("health", record);

        // 调用Python AI接口
        Map<String, Object> aiResult = aiHttpUtil.chatAi(param);
        if (aiResult == null || aiResult.get("answer") == null) {
            throw new BusinessException("AI服务返回结果异常");
        }
        String answer = aiResult.get("answer").toString();
        // 本地 RAG 没有 Dify 会话 ID，用 local- 前缀把同一轮聊天归到同一个历史会话
        String localSessionId = resolveLocalSessionId(dto);
        saveChat(userId, dto.getQuestion(), answer, aiResult.get("sources"), localSessionId);

        Map<String, Object> result = new HashMap<>(aiResult);
        result.put("conversationId", localSessionId);
        return result;
    }

    /**
     * 本地会话标识：清空聊天或首次提问时新建，后续沿用前端带回来的 local- ID。
     * 复用 dify_conversation_id 字段存储，避免额外加列。
     */
    private String resolveLocalSessionId(AiChatDTO dto) {
        String incoming = dto.getConversationId();
        if (!Boolean.TRUE.equals(dto.getNewSession())
                && incoming != null && incoming.startsWith("local-")) {
            return incoming;
        }
        return "local-" + UUID.randomUUID().toString().replace("-", "");
    }

    /**
     * 解析本轮使用的 Dify 会话 ID：
     * newSession=true（清空后首条）则开新会话；前端给了有效值就用；
     * 否则从数据库取该用户最近一次记录的会话 ID，重启后也能接上。
     */
    private String resolveConversationId(String fromFrontend, Boolean newSession, Long userId) {
        if (Boolean.TRUE.equals(newSession)) {
            return "";
        }
        // 本地回退产生的 local- 会话不能交给 Dify
        if (fromFrontend != null && !fromFrontend.isBlank() && !fromFrontend.startsWith("local-")) {
            return fromFrontend;
        }
        AiChat latest = aiChatMapper.selectOne(Wrappers.<AiChat>lambdaQuery()
                .eq(AiChat::getUserId, userId)
                .isNotNull(AiChat::getDifyConversationId)
                .ne(AiChat::getDifyConversationId, "")
                .notLikeRight(AiChat::getDifyConversationId, "local-")
                .orderByDesc(AiChat::getId)
                .last("LIMIT 1"));
        return latest == null ? "" : latest.getDifyConversationId();
    }

    /** 保存对话记录（含 RAG 溯源引用和 Dify 会话 ID）。 */
    private void saveChat(Long userId, String question, String answer, Object sources, String difyConversationId) {
        AiChat chat = new AiChat();
        chat.setUserId(userId);
        chat.setQuestion(question);
        chat.setAnswer(answer);
        if (sources != null) {
            chat.setSources(JSONUtil.toJsonStr(sources));
        }
        if (difyConversationId != null && !difyConversationId.isBlank()) {
            chat.setDifyConversationId(difyConversationId);
        }
        chat.setCreateTime(LocalDateTime.now());
        aiChatMapper.insert(chat);
    }

    @Override
    public Page<Map<String, Object>> getHistory(Long pageNum, Long pageSize, Long userId) {
        List<AiChat> chats = aiChatMapper.selectList(Wrappers.<AiChat>lambdaQuery()
                .eq(AiChat::getUserId, userId)
                .orderByAsc(AiChat::getId));

        // 按会话归组：同一 Dify 会话的问答合并为一段对话；无会话 ID 的单轮记录单独成组
        Map<String, List<AiChat>> grouped = new LinkedHashMap<>();
        for (AiChat chat : chats) {
            String key = (chat.getDifyConversationId() == null || chat.getDifyConversationId().isBlank())
                    ? "solo-" + chat.getId()
                    : chat.getDifyConversationId();
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(chat);
        }

        List<Map<String, Object>> sessions = new ArrayList<>();
        for (Map.Entry<String, List<AiChat>> entry : grouped.entrySet()) {
            List<AiChat> list = entry.getValue();
            AiChat first = list.get(0);
            AiChat last = list.get(list.size() - 1);
            Map<String, Object> session = new HashMap<>();
            session.put("sessionId", entry.getKey());
            session.put("title", first.getQuestion());
            session.put("rounds", list.size());
            session.put("createTime", first.getCreateTime());
            session.put("updateTime", last.getCreateTime());
            session.put("messages", list);
            sessions.add(session);
        }
        // 最近活跃的会话排前面
        sessions.sort((a, b) -> ((LocalDateTime) b.get("updateTime")).compareTo((LocalDateTime) a.get("updateTime")));

        int from = (int) ((pageNum - 1) * pageSize);
        int to = Math.min(from + pageSize.intValue(), sessions.size());
        List<Map<String, Object>> records = from >= sessions.size()
                ? Collections.emptyList() : sessions.subList(from, to);

        Page<Map<String, Object>> page = new Page<>(pageNum, pageSize, sessions.size());
        page.setRecords(records);
        return page;
    }

    @Override
    public void deleteHistory(Long id, Long userId) {
        // 限定 userId，避免删除他人记录
        int removed = aiChatMapper.delete(Wrappers.<AiChat>lambdaQuery()
                .eq(AiChat::getId, id)
                .eq(AiChat::getUserId, userId));
        if (removed == 0) {
            throw new BusinessException("记录不存在或无权删除");
        }
    }

    @Override
    public void deleteSession(String sessionId, Long userId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new BusinessException("会话标识不能为空");
        }
        if (sessionId.startsWith("solo-")) {
            deleteHistory(Long.parseLong(sessionId.substring(5)), userId);
            return;
        }
        int removed = aiChatMapper.delete(Wrappers.<AiChat>lambdaQuery()
                .eq(AiChat::getDifyConversationId, sessionId)
                .eq(AiChat::getUserId, userId));
        if (removed == 0) {
            throw new BusinessException("会话不存在或无权删除");
        }
    }

    @Override
    public void deleteSessions(List<String> sessionIds, Long userId) {
        if (sessionIds == null || sessionIds.isEmpty()) {
            throw new BusinessException("请选择要删除的对话");
        }
        List<Long> soloIds = new ArrayList<>();
        List<String> conversationIds = new ArrayList<>();
        for (String sessionId : sessionIds) {
            if (sessionId == null || sessionId.isBlank()) {
                continue;
            }
            if (sessionId.startsWith("solo-")) {
                try {
                    soloIds.add(Long.parseLong(sessionId.substring(5)));
                } catch (NumberFormatException ignored) {
                    // 非法 ID 直接跳过
                }
            } else {
                conversationIds.add(sessionId);
            }
        }
        if (!conversationIds.isEmpty()) {
            aiChatMapper.delete(Wrappers.<AiChat>lambdaQuery()
                    .eq(AiChat::getUserId, userId)
                    .in(AiChat::getDifyConversationId, conversationIds));
        }
        if (!soloIds.isEmpty()) {
            aiChatMapper.delete(Wrappers.<AiChat>lambdaQuery()
                    .eq(AiChat::getUserId, userId)
                    .in(AiChat::getId, soloIds));
        }
    }

    @Override
    public void clearHistory(Long userId) {
        aiChatMapper.delete(Wrappers.<AiChat>lambdaQuery()
                .eq(AiChat::getUserId, userId));
    }
}