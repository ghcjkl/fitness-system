package com.fitness.fitness.serviceimpl;

import cn.hutool.json.JSONUtil;
import com.fitness.fitness.config.RabbitMQConfig;
import com.fitness.fitness.dto.AiChatDTO;
import com.fitness.fitness.entity.AiTask;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.AiTaskMapper;
import com.fitness.fitness.service.AiChatService;
import com.fitness.fitness.service.AiTaskService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
public class AiTaskServiceImpl implements AiTaskService {

    public static final String PENDING = "PENDING";
    public static final String PROCESSING = "PROCESSING";
    public static final String DONE = "DONE";
    public static final String FAILED = "FAILED";

    @Autowired
    private AiTaskMapper aiTaskMapper;
    @Autowired
    private AiChatService aiChatService;
    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Override
    public Map<String, Object> submit(AiChatDTO dto, Long userId) {
        AiTask task = new AiTask();
        task.setUserId(userId);
        task.setQuestion(dto.getQuestion());
        task.setConversationId(dto.getConversationId());
        task.setNewSession(Boolean.TRUE.equals(dto.getNewSession()));
        task.setStatus(PENDING);
        task.setRetryCount(0);
        LocalDateTime now = LocalDateTime.now();
        task.setCreateTime(now);
        task.setUpdateTime(now);
        aiTaskMapper.insert(task);

        Map<String, Object> res = new HashMap<>();
        res.put("taskId", task.getId());
        try {
            rabbitTemplate.convertAndSend(RabbitMQConfig.AI_EXCHANGE, RabbitMQConfig.AI_ROUTING_KEY, task.getId());
            res.put("status", PENDING);
            res.put("async", true);
            log.info("AI 异步任务已提交: taskId={}, userId={}", task.getId(), userId);
        } catch (Exception e) {
            // 本地未启动 RabbitMQ 时降级同步执行，保证功能可用
            log.warn("RabbitMQ 不可用，任务 {} 降级为同步执行: {}", task.getId(), e.getMessage());
            res.put("async", false);
            try {
                Map<String, Object> result = aiChatService.chat(dto, userId);
                finishTask(task.getId(), result);
                res.put("status", DONE);
                res.put("result", result);
            } catch (Exception ex) {
                markFailed(task.getId(), ex.getMessage());
                res.put("status", FAILED);
                res.put("error", ex.getMessage());
            }
        }
        return res;
    }

    @Override
    public Map<String, Object> getTask(Long id, Long userId) {
        AiTask task = aiTaskMapper.selectById(id);
        if (task == null || !task.getUserId().equals(userId)) {
            throw new BusinessException("任务不存在或无权查看");
        }
        Map<String, Object> res = new HashMap<>();
        res.put("taskId", task.getId());
        res.put("status", task.getStatus());
        res.put("error", task.getError());
        res.put("createTime", task.getCreateTime());
        res.put("updateTime", task.getUpdateTime());
        if (DONE.equals(task.getStatus()) && task.getResultJson() != null && !task.getResultJson().isBlank()) {
            res.put("result", JSONUtil.parseObj(task.getResultJson()));
        }
        return res;
    }

    @Override
    public void execute(Long taskId) {
        AiTask task = aiTaskMapper.selectById(taskId);
        if (task == null) {
            log.warn("AI 任务不存在，忽略消息: taskId={}", taskId);
            return;
        }
        // 幂等：已成功的任务重复投递时直接跳过
        if (DONE.equals(task.getStatus())) {
            log.info("AI 任务已完成，忽略重复消息: taskId={}", taskId);
            return;
        }

        int attempt = (task.getRetryCount() == null ? 0 : task.getRetryCount()) + 1;
        AiTask update = new AiTask();
        update.setId(taskId);
        update.setStatus(PROCESSING);
        update.setRetryCount(attempt);
        update.setUpdateTime(LocalDateTime.now());
        aiTaskMapper.updateById(update);
        log.info("开始执行 AI 任务: taskId={}, 第 {} 次尝试", taskId, attempt);

        try {
            AiChatDTO dto = new AiChatDTO();
            dto.setQuestion(task.getQuestion());
            dto.setConversationId(task.getConversationId());
            dto.setNewSession(task.getNewSession());
            Map<String, Object> result = aiChatService.chat(dto, task.getUserId());
            finishTask(taskId, result);
            log.info("AI 任务执行完成: taskId={}", taskId);
        } catch (Exception e) {
            log.error("AI 任务执行失败: taskId={}, 第 {} 次尝试: {}", taskId, attempt, e.getMessage());
            AiTask errorUpdate = new AiTask();
            errorUpdate.setId(taskId);
            errorUpdate.setError(truncate(e.getMessage()));
            errorUpdate.setUpdateTime(LocalDateTime.now());
            aiTaskMapper.updateById(errorUpdate);
            // 抛出异常，交给 Spring AMQP 重试；重试耗尽后进入死信队列
            throw new RuntimeException("AI 任务执行失败: " + e.getMessage(), e);
        }
    }

    @Override
    public void markFailed(Long taskId, String reason) {
        AiTask task = aiTaskMapper.selectById(taskId);
        if (task == null || DONE.equals(task.getStatus())) {
            return;
        }
        AiTask update = new AiTask();
        update.setId(taskId);
        update.setStatus(FAILED);
        String msg = task.getError() == null || task.getError().isBlank() ? reason : task.getError();
        update.setError(truncate(msg));
        update.setUpdateTime(LocalDateTime.now());
        aiTaskMapper.updateById(update);
        log.error("AI 任务最终失败: taskId={}, reason={}", taskId, msg);
    }

    private void finishTask(Long taskId, Map<String, Object> result) {
        AiTask update = new AiTask();
        update.setId(taskId);
        update.setStatus(DONE);
        update.setResultJson(JSONUtil.toJsonStr(result));
        update.setError("");
        update.setUpdateTime(LocalDateTime.now());
        aiTaskMapper.updateById(update);
    }

    private String truncate(String msg) {
        if (msg == null) {
            return "";
        }
        return msg.length() > 900 ? msg.substring(0, 900) : msg;
    }
}
