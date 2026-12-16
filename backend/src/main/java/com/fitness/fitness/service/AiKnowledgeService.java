package com.fitness.fitness.service;

import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * RAG 知识库管理：转发到 Python 服务
 */
public interface AiKnowledgeService {

    /**
     * 上传文档，自动解析切块并入库
     */
    Map<String, Object> upload(MultipartFile file, String title);

    /**
     * 分页查询知识库文档，keyword 为空时查询全部
     */
    Map<String, Object> documents(long pageNum, long pageSize, String keyword);

    /**
     * 查看某文档的切块
     */
    Map<String, Object> chunks(long id);

    /**
     * 删除文档及其切块
     */
    Map<String, Object> delete(long id);
}
