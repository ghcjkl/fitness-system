package com.fitness.fitness.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.Food;
import com.fitness.fitness.entity.SysLog;
import com.fitness.fitness.entity.User;

import java.util.Map;

public interface AdminService {

    Map<String, Object> overview();

    Page<User> pageUsers(Long pageNum, Long pageSize, String keyword);
    void updateUserStatus(Long targetId, Integer status, Long adminId);
    void resetPassword(Long targetId);
    void deleteCommunity(Long id);
    Page<SysLog> pageLogs(Long pageNum, Long pageSize);

    Page<Food> pageFoods(Long pageNum, Long pageSize, String keyword, String category);
    void saveFood(Food food);
    void updateFood(Long id, Food food);
    void deleteFood(Long id);
}
