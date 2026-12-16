package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.entity.AiPlan;
import com.fitness.fitness.entity.AiPlanAdopt;
import com.fitness.fitness.entity.Diet;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.AiPlanAdoptMapper;
import com.fitness.fitness.mapper.AiPlanMapper;
import com.fitness.fitness.mapper.DietMapper;
import com.fitness.fitness.mapper.SportMapper;
import com.fitness.fitness.service.HealthRecordService;
import com.fitness.fitness.util.AiHttpUtil;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 方案采纳时的餐次解析与运动安排测试
 */
@ExtendWith(MockitoExtension.class)
class AiPlanServiceImplTest {

    @Mock
    private AiPlanMapper aiPlanMapper;
    @Mock
    private AiPlanAdoptMapper adoptMapper;
    @Mock
    private DietMapper dietMapper;
    @Mock
    private SportMapper sportMapper;
    @Mock
    private AiHttpUtil aiHttpUtil;
    @Mock
    private HealthRecordService healthRecordService;
    @InjectMocks
    private AiPlanServiceImpl aiPlanService;

    private AiPlan plan(String planType, String content) {
        AiPlan plan = new AiPlan();
        plan.setId(3L);
        plan.setUserId(1L);
        plan.setPlanType(planType);
        plan.setContent(content);
        return plan;
    }

    @Test
    @DisplayName("标准格式饮食方案解析出三个餐次并写入三条记录")
    void adopt_dietStandardContent_insertsThreeRecords() {
        String content = "每日目标：1800 kcal，蛋白质 90 g，脂肪 60 g，碳水 200 g\n"
                + "早餐（约 25%，约 450 kcal）\n"
                + "- 燕麦 50g + 牛奶 200ml\n"
                + "午餐（约 40%，约 720 kcal）\n"
                + "- 米饭 150g + 鸡胸肉 120g\n"
                + "晚餐（约 35%，约 630 kcal）\n"
                + "- 西兰花 200g + 三文鱼 100g";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("DIET", content));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> result = aiPlanService.adopt(3L, 1L);

        assertEquals(3, result.get("added"));
        ArgumentCaptor<Diet> captor = ArgumentCaptor.forClass(Diet.class);
        verify(dietMapper, times(3)).insert(captor.capture());
        List<Diet> diets = captor.getAllValues();
        assertEquals("早餐", diets.get(0).getMealType());
        assertEquals(450.0, diets.get(0).getCalorie(), 0.001);
        // 蛋白质目标 90 g 按早餐占比 25% 拆分
        assertEquals(22.5, diets.get(0).getProtein(), 0.001);
        assertEquals("午餐", diets.get(1).getMealType());
        assertEquals("晚餐", diets.get(2).getMealType());
        assertEquals(1L, diets.get(0).getUserId());
        assertEquals(LocalDate.now(), diets.get(0).getRecordDate());
        verify(adoptMapper).insert(any(AiPlanAdopt.class));
    }

    @Test
    @DisplayName("餐次标题全角半角混用时抛 BusinessException")
    void adopt_dietHeaderNotMatched_throws() {
        String content = "每日目标：1800 kcal，蛋白质 90 g\n"
                + "早餐(约 25%, 约 450 kcal)\n"
                + "- 燕麦 50g";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("DIET", content));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> aiPlanService.adopt(3L, 1L));

        assertEquals("方案中没有可采纳的餐次内容", ex.getMessage());
        verify(dietMapper, never()).insert(any(Diet.class));
    }

    @Test
    @DisplayName("营养占比超过 100% 时按 100% 截断")
    void adopt_dietPercentageOver100_clippedToTarget() {
        String content = "每日目标：2000 kcal，蛋白质 100 g，脂肪 70 g，碳水 250 g\n"
                + "加餐（约 150%，约 300 kcal）\n"
                + "- 坚果 30g";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("DIET", content));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> result = aiPlanService.adopt(3L, 1L);

        assertEquals(1, result.get("added"));
        ArgumentCaptor<Diet> captor = ArgumentCaptor.forClass(Diet.class);
        verify(dietMapper).insert(captor.capture());
        Diet diet = captor.getValue();
        assertEquals(100.0, diet.getProtein(), 0.001);
        assertTrue(diet.getProtein() <= 100.0);
        assertEquals("加餐", diet.getMealType());
    }

    @Test
    @DisplayName("运动方案当天是休息日时返回 added=0 且不写入记录")
    void adopt_sportRestDay_returnsZeroAdded() {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        String weekDay = names[LocalDate.now().getDayOfWeek().getValue() - 1];
        String content = weekDay + "  休息日拉伸放松\n"
                + "备注：全天饮水 2000ml";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("SPORT", content));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> result = aiPlanService.adopt(3L, 1L);

        assertEquals(0, result.get("added"));
        assertTrue(result.get("message").toString().contains("休息日"));
        verify(sportMapper, never()).insert(any());
        verify(adoptMapper, never()).insert(any(AiPlanAdopt.class));
    }
}
