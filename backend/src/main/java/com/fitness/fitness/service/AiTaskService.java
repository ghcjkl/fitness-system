package com.fitness.fitness.service;

import com.fitness.fitness.dto.AiChatDTO;

import java.util.Map;

public interface AiTaskService {

    /** 提交异步问答任务：落库 + 发送 MQ；MQ 不可用时降级为同步执行 */
    Map<String, Object> submit(AiChatDTO dto, Long userId);

    /** 查询任务状态与结果（校验归属） */
    Map<String, Object> getTask(Long id, Long userId);

    /** 消费者执行任务：成功写 DONE，失败抛异常触发 MQ 重试 */
    void execute(Long taskId);

    /** 任务最终失败（死信队列回调） */
    void markFailed(Long taskId, String reason);
}
