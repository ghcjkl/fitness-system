package com.fitness.fitness.mq;

import com.fitness.fitness.config.RabbitMQConfig;
import com.fitness.fitness.service.AiTaskService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * AI 问答异步消费者：正常队列执行任务，死信队列兜底标记失败
 */
@Slf4j
@Component
public class AiTaskConsumer {

    @Autowired
    private AiTaskService aiTaskService;

    @RabbitListener(queues = RabbitMQConfig.AI_QUEUE)
    public void consume(Long taskId) {
        aiTaskService.execute(taskId);
    }

    @RabbitListener(queues = RabbitMQConfig.DLQ_QUEUE)
    public void consumeDead(Long taskId) {
        log.warn("收到死信消息，任务标记失败: taskId={}", taskId);
        aiTaskService.markFailed(taskId, "AI 任务重试多次后仍失败，已进入死信队列");
    }
}
