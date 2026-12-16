package com.fitness.fitness.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.Food;
import com.fitness.fitness.service.FoodService;
import com.fitness.fitness.vo.Result;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Validated
@RestController
@RequestMapping("/food")
public class FoodController {

    @Autowired
    private FoodService foodService;

    /**
     * 食材搜索（饮食打卡联想 / 食材百科列表）
     */
    @GetMapping("/search")
    public Result<Page<Food>> search(@RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) String category,
                                     @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") Long pageNum,
                                     @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") Long pageSize) {
        return Result.success(foodService.search(keyword, category, pageNum, pageSize));
    }

    /**
     * 食材分类列表
     */
    @GetMapping("/categories")
    public Result<List<String>> categories() {
        return Result.success(foodService.listCategories());
    }

    /**
     * 食材详情
     */
    @GetMapping("/{id}")
    public Result<Food> detail(@PathVariable Long id) {
        return Result.success(foodService.getDetail(id));
    }
}
