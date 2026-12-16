package com.fitness.fitness.util;

import com.fitness.fitness.exception.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Python AI 服务的统一调用入口。
 * 统一超时配置（见 WebClientConfig）与异常转换，各 Service 不再重复 try/catch。
 */
@Component
public class AiHttpUtil {

    private static final Pattern DETAIL_PATTERN = Pattern.compile("\"detail\"\\s*:\\s*\"([^\"]+)\"");
    private static final String OFFLINE_MSG = "AI 服务暂不可用，请先启动 Python 服务（127.0.0.1:8000）";

    private final WebClient aiWebClient;

    @Value("${fitness.ai.rag-token:}")
    private String ragToken;

    @Autowired
    public AiHttpUtil(WebClient aiWebClient) {
        this.aiWebClient = aiWebClient;
    }

    /**
     * 同步调用AI问答接口
     * @param param 请求参数（用户档案+提问）
     * @return AI返回方案JSON
     */
    public Map<String, Object> chatAi(Map<String, Object> param) {
        return postAi("/rag/chat", param);
    }

    /**
     * 只检索不生成，供 Dify 工作流前置检索使用。
     * @param question 用户问题
     * @return 包含 context、sources、retrieval 的 JSON
     */
    public Map<String, Object> retrieve(String question) {
        Map<String, Object> body = new HashMap<>();
        body.put("question", question);
        return call(() -> {
            WebClient.RequestBodySpec spec = aiWebClient.post().uri("/rag/retrieve");
            if (ragToken != null && !ragToken.isBlank()) {
                spec = spec.header("X-RAG-Token", ragToken);
            }
            return spec.bodyValue(body).retrieve().bodyToMono(Map.class);
        });
    }

    /**
     * 同步调用Python服务的通用POST接口
     * @param uri 相对路径，如 /rag/plan/diet
     * @param body 请求体
     * @return AI返回JSON
     */
    public Map<String, Object> postAi(String uri, Object body) {
        return call(() -> aiWebClient.post()
                .uri(uri)
                .bodyValue(body)
                .retrieve()
                .bodyToMono(Map.class));
    }

    /**
     * 同步调用通用GET接口，支持 URI 模板变量（如 /x?keyword={k}），变量值由框架统一转义
     */
    public Map<String, Object> getAi(String uri, Object... uriVars) {
        return call(() -> aiWebClient.get()
                .uri(uri, uriVars)
                .retrieve()
                .bodyToMono(Map.class));
    }

    /**
     * 同步调用通用DELETE接口
     */
    public Map<String, Object> deleteAi(String uri) {
        return call(() -> aiWebClient.delete()
                .uri(uri)
                .retrieve()
                .bodyToMono(Map.class));
    }

    /**
     * 同步调用表单上传接口
     */
    public Map<String, Object> postMultipart(String uri, MultipartBodyBuilder builder) {
        return call(() -> aiWebClient.post()
                .uri(uri)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(BodyInserters.fromMultipartData(builder.build()))
                .retrieve()
                .bodyToMono(Map.class));
    }

    /**
     * 调用本地 OCR 服务识别体检报告，返回包含 text、lines 的结果
     */
    public Map<String, Object> ocr(byte[] bytes, String filename) {
        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename == null || filename.isBlank() ? "report.png" : filename;
            }
        });
        return call(() -> {
            WebClient.RequestBodySpec spec = aiWebClient.post().uri("/ocr/recognize");
            if (ragToken != null && !ragToken.isBlank()) {
                spec = spec.header("X-RAG-Token", ragToken);
            }
            return spec.contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(BodyInserters.fromMultipartData(builder.build()))
                    .retrieve()
                    .bodyToMono(Map.class);
        });
    }

    // 阻塞同步执行，并把所有异常统一转为业务异常
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, Object> call(Supplier<Mono<Map>> request) {
        try {
            return request.get().block();
        } catch (Exception e) {
            throw wrap(e);
        }
    }

    /**
     * 把 Python 返回的 detail 转成业务提示；其他异常统一提示服务未启动
     */
    private BusinessException wrap(Exception e) {
        if (e instanceof WebClientResponseException response) {
            Matcher matcher = DETAIL_PATTERN.matcher(response.getResponseBodyAsString());
            if (matcher.find()) {
                return new BusinessException(matcher.group(1));
            }
            return new BusinessException("AI 服务调用失败（HTTP " + response.getStatusCode().value() + "）");
        }
        return new BusinessException(OFFLINE_MSG);
    }
}
