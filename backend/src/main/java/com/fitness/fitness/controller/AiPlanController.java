package com.fitness.fitness.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.dto.PlanRequestDTO;
import com.fitness.fitness.entity.AiPlan;
import com.fitness.fitness.service.AiPlanService;
import com.fitness.fitness.vo.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Validated
@RestController
@RequestMapping("/ai/plan")
public class AiPlanController {

    @Autowired
    private AiPlanService aiPlanService;

    /**
     * 生成个性化方案，type 支持 diet / sport
     */
    @PostMapping("/{type}")
    public Result<Map<String, Object>> generate(@PathVariable String type,
                                                @RequestBody(required = false) PlanRequestDTO dto,
                                                HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        String remark = dto == null ? null : dto.getRemark();
        return Result.success(aiPlanService.generate(type, remark, userId), "方案生成完成");
    }

    /**
     * 查询最近一次方案
     */
    @GetMapping("/latest")
    public Result<AiPlan> latest(@RequestParam String type, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(aiPlanService.latest(type, userId));
    }

    /**
     * 查询方案历史
     */
    @GetMapping("/history")
    public Result<Page<AiPlan>> history(@RequestParam String type,
                                        @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") Long pageNum,
                                        @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") Long pageSize,
                                        HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(aiPlanService.history(type, pageNum, pageSize, userId));
    }

    /**
     * 采纳方案：饮食方案写入今日四餐，运动方案写入今日训练
     */
    @PostMapping("/{id}/adopt")
    public Result<Map<String, Object>> adopt(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(aiPlanService.adopt(id, userId), "采纳成功");
    }
}
