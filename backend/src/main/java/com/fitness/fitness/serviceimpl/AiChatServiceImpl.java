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
        boolean retrievalFailed = false;
        if ("dify".equalsIgnoreCase(aiProvider) && difyClient.isConfigured()) {
            // Dify 不直接调 HTTP 检索，改由 Java 先取上下文再作为 inputs 传入
            String context = null;
            try {
                Map<String, Object> retrieved = aiHttpUtil.retrieve(dto.getQuestion());
                context = retrieved == null || retrieved.get("context") == null
                        ? "" : retrieved.get("context").toString();
            } catch (Exception e) {
                // 检索失败时不拿空上下文去问 Dify，直接转本地 RAG，避免生成无依据回答
                log.warn("Dify 前置检索失败，转本地 RAG: {}", e.getMessage());
                retrievalFailed = true;
            }
            if (!retrievalFailed) {
                try {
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
                        result.put("retrieval", "dify");
                        result.put("conversationId", conversationId);
                        return result;
                    }
                    log.warn("Dify 返回空 answer，回退本地 RAG");
                } catch (Exception e) {
                    log.warn("Dify 调用失败，回退本地 RAG: {}", e.getMessage());
                }
            }
        }

        // 本地 RAG：用户提问 + 用户健康档案 + 当前会话最近几轮问答
        // 会话 ID 先算出来，才能把同一会话的历史一起传给 Python 拼 Prompt
        String localSessionId = resolveLocalSessionId(dto);
        Map<String, Object> param = new HashMap<>();
        param.put("question", dto.getQuestion());
        param.put("health", record);
        List<Map<String, Object>> history = recentHistory(userId, localSessionId);
        if (!history.isEmpty()) {
            param.put("history", history);
        }

        // 调用Python AI接口
        Map<String, Object> aiResult = aiHttpUtil.chatAi(param);
        if (aiResult == null || aiResult.get("answer") == null) {
            throw new BusinessException("AI服务返回结果异常");
        }
        String answer = aiResult.get("answer").toString();
        saveChat(userId, dto.getQuestion(), answer, aiResult.get("sources"), localSessionId);

        Map<String, Object> result = new HashMap<>(aiResult);
        result.put("conversationId", localSessionId);
        if (retrievalFailed) {
            // 标记本条走了检索失败降级，供前端提示回答未引用知识库
            result.put("retrieval", "fallback-local");
        }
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
     * 多轮记忆：取当前 local 会话最近 3 轮问答，按时间正序拼成 role/content 列表。
     * 清空聊天后新会话没有历史，天然就是首轮。
     */
    private List<Map<String, Object>> recentHistory(Long userId, String sessionId) {
        List<Map<String, Object>> history = new ArrayList<>();
        if (sessionId == null || sessionId.isBlank()) {
            return history;
        }
        List<AiChat> recent = aiChatMapper.selectList(Wrappers.<AiChat>lambdaQuery()
                .eq(AiChat::getUserId, userId)
                .eq(AiChat::getDifyConversationId, sessionId)
                .orderByDesc(AiChat::getId)
                .last("LIMIT 3"));
        if (recent == null || recent.isEmpty()) {
            return history;
        }
        // 查询是倒序取的，反转后才是正常对话顺序
        List<AiChat> ordered = new ArrayList<>(recent);
        Collections.reverse(ordered);
        for (AiChat chat : ordered) {
            if (chat.getQuestion() != null && !chat.getQuestion().isBlank()) {
                history.add(message("user", chat.getQuestion()));
            }
            if (chat.getAnswer() != null && !chat.getAnswer().isBlank()) {
                history.add(message("assistant", chat.getAnswer()));
            }
        }
        return history;
    }

    //拼装一条历史消息
    private Map<String, Object> message(String role, String content) {
        Map<String, Object> item = new HashMap<>();
        item.put("role", role);
        item.put("content", content);
        return item;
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

    //保存对话记录（含 RAG 溯源引用和 Dify 会话 ID）。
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
        // 只取会话归组需要的字段，回答正文按当前页再查，避免把该用户全部问答读进内存
        List<AiChat> briefs = aiChatMapper.selectList(Wrappers.<AiChat>lambdaQuery()
                .select(AiChat::getId, AiChat::getQuestion, AiChat::getDifyConversationId, AiChat::getCreateTime)
                .eq(AiChat::getUserId, userId)
                .orderByAsc(AiChat::getId));

        // 按会话归组：同一Dify会话的问答合并为一段对话；无会话ID的单轮记录单独成组
        Map<String, List<AiChat>> grouped = new LinkedHashMap<>();
        for (AiChat chat : briefs) {
            grouped.computeIfAbsent(sessionKey(chat), k -> new ArrayList<>()).add(chat);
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
            session.put("messages", new ArrayList<AiChat>());
            sessions.add(session);
        }
        // 最近活跃的会话排前面
        sessions.sort((a, b) -> ((LocalDateTime) b.get("updateTime")).compareTo((LocalDateTime) a.get("updateTime")));

        // 分页参数兜底：页码至少为 1、每页 1~100 条，避免from为负或位移溢出
        long safePage = pageNum == null || pageNum < 1 ? 1L : pageNum;
        long safeSize = pageSize == null ? 10L : Math.min(Math.max(pageSize, 1L), 100L);
        long offset = safePage - 1 > Integer.MAX_VALUE / safeSize
                ? Integer.MAX_VALUE : (safePage - 1) * safeSize;
        int from = (int) Math.min(offset, sessions.size());
        int to = (int) Math.min(offset + safeSize, sessions.size());
        List<Map<String, Object>> records = from >= to
                ? Collections.emptyList() : sessions.subList(from, to);
        // 只加载当前页会话的完整问答
        fillMessages(records, userId);

        Page<Map<String, Object>> page = new Page<>(safePage, safeSize, sessions.size());
        page.setRecords(records);
        return page;
    }

    // 会话标识：有 Dify 会话 ID 就用它，没有的单轮记录用 solo-记录ID
    private String sessionKey(AiChat chat) {
        String conversationId = chat.getDifyConversationId();
        return conversationId == null || conversationId.isBlank() ? "solo-" + chat.getId() : conversationId;
    }

    // 按当前页的会话批量取完整问答，再按会话挂回对应记录
    private void fillMessages(List<Map<String, Object>> records, Long userId) {
        if (records.isEmpty()) {
            return;
        }
        List<String> conversationIds = new ArrayList<>();
        List<Long> soloIds = new ArrayList<>();
        for (Map<String, Object> record : records) {
            String sessionId = record.get("sessionId").toString();
            if (sessionId.startsWith("solo-")) {
                soloIds.add(Long.parseLong(sessionId.substring(5)));
            } else {
                conversationIds.add(sessionId);
            }
        }
        var query = Wrappers.<AiChat>lambdaQuery().eq(AiChat::getUserId, userId);
        if (conversationIds.isEmpty()) {
            query.in(AiChat::getId, soloIds);
        } else if (soloIds.isEmpty()) {
            query.in(AiChat::getDifyConversationId, conversationIds);
        } else {
            query.and(w -> w.in(AiChat::getDifyConversationId, conversationIds)
                    .or().in(AiChat::getId, soloIds));
        }
        query.orderByAsc(AiChat::getId);

        Map<String, List<AiChat>> messages = new HashMap<>();
        for (AiChat chat : aiChatMapper.selectList(query)) {
            messages.computeIfAbsent(sessionKey(chat), k -> new ArrayList<>()).add(chat);
        }
        for (Map<String, Object> record : records) {
            String sessionId = record.get("sessionId").toString();
            record.put("messages", messages.getOrDefault(sessionId, Collections.emptyList()));
        }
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
            try {
                deleteHistory(Long.parseLong(sessionId.substring(5)), userId);
            } catch (NumberFormatException e) {
                // 非法 solo- 标识按会话不存在处理，避免抛 500
                throw new BusinessException("会话不存在或无权删除");
            }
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