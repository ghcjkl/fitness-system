package com.fitness.fitness.util;

import cn.hutool.json.JSONUtil;
import com.fitness.fitness.exception.BusinessException;
import io.netty.channel.ChannelOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Dify Chatflow 调用入口。
 * 只有 fitness.ai.provider=dify 且配置了 api-key 时才真正调用，
 * 调用失败由业务层回退到本地 Python RAG，保证线上可用性。
 */
@Component
public class DifyClient {

    private final WebClient webClient;
    private final String apiKey;

    public DifyClient(@Value("${fitness.ai.dify.base-url:}") String baseUrl,
                      @Value("${fitness.ai.dify.api-key:}") String apiKey,
                      @Value("${fitness.ai.dify.timeout-seconds:120}") long timeoutSeconds) {
        this.apiKey = apiKey;
        String url = (baseUrl == null || baseUrl.isBlank()) ? "http://127.0.0.1/v1" : baseUrl;
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 5000)
                .responseTimeout(Duration.ofSeconds(timeoutSeconds));
        this.webClient = WebClient.builder()
                .baseUrl(url)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .codecs(codecs -> codecs.defaultCodecs().maxInMemorySize(4 * 1024 * 1024))
                .build();
    }

    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank();
    }

    /**
     * 阻塞调用 Dify 对话接口，多轮会话由 conversationId 维持。
     *
     * @param query          用户本轮输入
     * @param health         健康档案，作为 inputs.health 传给工作流
     * @param context        前置检索上下文，作为 inputs.context 传给工作流
     * @param conversationId Dify 会话 ID，首轮传空字符串
     * @param userId         业务用户 ID，作为 Dify 的 user 标识
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Map<String, Object> chat(String query, Object health, String context, String conversationId, Long userId) {
        if (!isConfigured()) {
            throw new BusinessException("Dify 未配置 api-key");
        }
        Map<String, Object> inputs = new HashMap<>();
        inputs.put("health", health == null ? "{}" : JSONUtil.toJsonStr(health));
        inputs.put("context", context == null ? "" : context);

        Map<String, Object> body = new HashMap<>();
        body.put("inputs", inputs);
        body.put("query", query);
        body.put("response_mode", "blocking");
        body.put("conversation_id", conversationId == null ? "" : conversationId);
        body.put("user", "fitness-" + userId);

        try {
            return webClient.post()
                    .uri("/chat-messages")
                    .header("Authorization", "Bearer " + apiKey)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();
        } catch (WebClientResponseException e) {
            throw new BusinessException("Dify 调用失败（HTTP " + e.getStatusCode().value() + "）");
        } catch (Exception e) {
            throw new BusinessException("Dify 服务不可用：" + e.getMessage());
        }
    }
}
