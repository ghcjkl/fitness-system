package com.fitness.fitness.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 问答异步化：业务队列 + 死信队列。
 * 消费失败重试 3 次后仍失败，消息进入死信队列，由 DlqConsumer 标记任务 FAILED。
 */
@Configuration
public class RabbitMQConfig {

    public static final String AI_EXCHANGE = "fitness.ai.exchange";
    public static final String AI_QUEUE = "fitness.ai.chat.queue";
    public static final String AI_ROUTING_KEY = "ai.chat";

    public static final String DLX_EXCHANGE = "fitness.ai.dlx";
    public static final String DLQ_QUEUE = "fitness.ai.chat.dlq";
    public static final String DLQ_ROUTING_KEY = "ai.chat.dead";

    @Bean
    public DirectExchange aiExchange() {
        return new DirectExchange(AI_EXCHANGE, true, false);
    }

    @Bean
    public Queue aiQueue() {
        return QueueBuilder.durable(AI_QUEUE)
                .deadLetterExchange(DLX_EXCHANGE)
                .deadLetterRoutingKey(DLQ_ROUTING_KEY)
                .build();
    }

    @Bean
    public Binding aiBinding() {
        return BindingBuilder.bind(aiQueue()).to(aiExchange()).with(AI_ROUTING_KEY);
    }

    @Bean
    public DirectExchange dlxExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue dlqQueue() {
        return QueueBuilder.durable(DLQ_QUEUE).build();
    }

    @Bean
    public Binding dlqBinding() {
        return BindingBuilder.bind(dlqQueue()).to(dlxExchange()).with(DLQ_ROUTING_KEY);
    }

    /** 消息体使用 JSON，生产/消费端统一序列化方式 */
    @Bean
    public Jackson2JsonMessageConverter messageConverter() {
        return new Jackson2JsonMessageConverter();
    }
}
