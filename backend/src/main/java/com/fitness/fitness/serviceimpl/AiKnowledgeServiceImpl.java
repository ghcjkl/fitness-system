package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.service.AiKnowledgeService;
import com.fitness.fitness.util.AiHttpUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

@Service
public class AiKnowledgeServiceImpl implements AiKnowledgeService {

    @Autowired
    private AiHttpUtil aiHttpUtil;

    @Override
    public Map<String, Object> upload(MultipartFile file, String title) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的文件");
        }
        String filename = StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "未命名.txt";
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException("读取上传文件失败");
        }

        MultipartBodyBuilder builder = new MultipartBodyBuilder();
        builder.part("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        if (StringUtils.hasText(title)) {
            builder.part("title", title.trim());
        }
        return aiHttpUtil.postMultipart("/knowledge/upload", builder);
    }

    @Override
    public Map<String, Object> documents(long pageNum, long pageSize, String keyword) {
        String uri = "/knowledge/documents?pageNum={pageNum}&pageSize={pageSize}";
        if (StringUtils.hasText(keyword)) {
            return aiHttpUtil.getAi(uri + "&keyword={keyword}", pageNum, pageSize, keyword.trim());
        }
        return aiHttpUtil.getAi(uri, pageNum, pageSize);
    }

    @Override
    public Map<String, Object> chunks(long id) {
        return aiHttpUtil.getAi("/knowledge/documents/" + id + "/chunks");
    }

    @Override
    public Map<String, Object> delete(long id) {
        return aiHttpUtil.deleteAi("/knowledge/documents/" + id);
    }
}
