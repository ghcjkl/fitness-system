package com.fitness.fitness.controller;

import com.fitness.fitness.service.AiKnowledgeService;
import com.fitness.fitness.vo.Result;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@Validated
@RestController
@RequestMapping("/ai/knowledge")
public class AiKnowledgeController {

    @Autowired
    private AiKnowledgeService aiKnowledgeService;

    /**
     * 上传知识文档（.md / .txt / .docx），自动解析切块并向量化
     */
    @PostMapping("/upload")
    public Result<Map<String, Object>> upload(@RequestParam("file") MultipartFile file,
                                              @RequestParam(value = "title", required = false) String title) {
        return Result.success(aiKnowledgeService.upload(file, title), "上传成功");
    }

    /**
     * 分页查询知识库文档
     */
    @GetMapping("/documents")
    public Result<Map<String, Object>> documents(@RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") long pageNum,
                                                 @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") long pageSize,
                                                 @RequestParam(required = false) String keyword) {
        return Result.success(aiKnowledgeService.documents(pageNum, pageSize, keyword));
    }

    /**
     * 查看某文档的切块详情
     */
    @GetMapping("/documents/{id}/chunks")
    public Result<Map<String, Object>> chunks(@PathVariable long id) {
        return Result.success(aiKnowledgeService.chunks(id));
    }

    /**
     * 删除文档及其切块
     */
    @DeleteMapping("/documents/{id}")
    public Result<Map<String, Object>> delete(@PathVariable long id) {
        return Result.success(aiKnowledgeService.delete(id), "删除成功");
    }
}
