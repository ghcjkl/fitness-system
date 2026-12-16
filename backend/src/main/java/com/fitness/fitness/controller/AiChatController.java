package com.fitness.fitness.controller;

import com.fitness.fitness.dto.AiChatDTO;
import com.fitness.fitness.service.AiChatService;
import com.fitness.fitness.service.AiTaskService;
import com.fitness.fitness.vo.Result;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Validated
@RestController
@RequestMapping("/ai")
public class AiChatController {

    @Autowired
    private AiChatService aiChatService;
    @Autowired
    private AiTaskService aiTaskService;

    /**
     * 发起AI问答，调用Python后端生成饮食运动方案
     */
    @PostMapping("/chat")
    public Result<Map<String, Object>> chat(@Valid @RequestBody AiChatDTO dto, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        Map<String, Object> res = aiChatService.chat(dto, userId);
        return Result.success(res, "AI方案生成完成");
    }

    /**
     * 异步发起AI问答：任务写入 ai_task 后投递 RabbitMQ，立即返回 taskId
     */
    @PostMapping("/chat/async")
    public Result<Map<String, Object>> chatAsync(@Valid @RequestBody AiChatDTO dto, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        Map<String, Object> res = aiTaskService.submit(dto, userId);
        return Result.success(res, "任务已提交");
    }

    /**
     * 查询异步任务状态与结果，前端轮询此接口
     */
    @GetMapping("/chat/task/{id}")
    public Result<Map<String, Object>> chatTask(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(aiTaskService.getTask(id, userId));
    }

    /**
     * 查询历史对话记录：按会话归组，每段对话包含完整的问答数组
     */
    @GetMapping("/history")
    public Result<Page<Map<String, Object>>> history(@RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") Long pageNum,
                                                     @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") Long pageSize,
                                                     HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        Page<Map<String, Object>> page = aiChatService.getHistory(pageNum, pageSize, userId);
        return Result.success(page);
    }

    /**
     * 删除整段对话
     */
    @DeleteMapping("/history/session/{sessionId}")
    public Result<Void> deleteSession(@PathVariable String sessionId, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        aiChatService.deleteSession(sessionId, userId);
        return Result.success(null, "删除成功");
    }

    /**
     * 批量删除整段对话
     */
    @DeleteMapping("/history/session")
    public Result<Void> deleteSessions(@RequestBody List<String> sessionIds, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        aiChatService.deleteSessions(sessionIds, userId);
        return Result.success(null, "删除成功");
    }

    /**
     * 清空当前用户的全部问答历史
     */
    @DeleteMapping("/history/all")
    public Result<Void> clearHistory(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        aiChatService.clearHistory(userId);
        return Result.success(null, "已清空");
    }

    /**
     * 删除单条历史对话记录
     */
    @DeleteMapping("/history/{id}")
    public Result<Void> deleteHistory(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        aiChatService.deleteHistory(id, userId);
        return Result.success(null, "删除成功");
    }
}