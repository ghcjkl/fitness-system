package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.entity.AiPlan;
import com.fitness.fitness.entity.AiPlanAdopt;
import com.fitness.fitness.entity.Diet;
import com.fitness.fitness.entity.HealthRecord;
import com.fitness.fitness.entity.Sport;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AI 方案按结构化 plan 采纳的测试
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

    private AiPlan plan(String planType, String planJson) {
        AiPlan plan = new AiPlan();
        plan.setId(3L);
        plan.setUserId(1L);
        plan.setPlanType(planType);
        plan.setContent("方案正文");
        plan.setPlanJson(planJson);
        return plan;
    }

    private String weekDay() {
        String[] names = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        return names[LocalDate.now().getDayOfWeek().getValue() - 1];
    }

    @Test
    @DisplayName("结构化饮食方案按餐次写入记录，营养素按占比拆分")
    void adopt_dietStruct_insertsMealRecords() {
        String json = "{"
                + "\"type\":\"diet\","
                + "\"targets\":{\"calories\":1800,\"protein\":90,\"fat\":60,\"carbs\":200},"
                + "\"meals\":["
                + "{\"name\":\"早餐\",\"pct\":25,\"kcal\":450,\"items\":[\"燕麦 50g\",\"牛奶 200ml\"]},"
                + "{\"name\":\"午餐\",\"pct\":40,\"kcal\":720,\"items\":[\"米饭 150g\",\"鸡胸肉 120g\"]},"
                + "{\"name\":\"晚餐\",\"pct\":35,\"kcal\":630,\"items\":[\"西兰花 200g\",\"三文鱼 100g\"]}"
                + "]}";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("DIET", json));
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
        assertEquals("燕麦 50g、牛奶 200ml", diets.get(0).getFoodName());
        assertEquals("午餐", diets.get(1).getMealType());
        assertEquals("晚餐", diets.get(2).getMealType());
        assertEquals(1L, diets.get(0).getUserId());
        assertEquals(LocalDate.now(), diets.get(0).getRecordDate());
        verify(adoptMapper).insert(any(AiPlanAdopt.class));
    }

    @Test
    @DisplayName("营养占比超过 100% 时按 100% 截断")
    void adopt_dietPercentageOver100_clippedToTarget() {
        String json = "{"
                + "\"targets\":{\"calories\":2000,\"protein\":100,\"fat\":70,\"carbs\":250},"
                + "\"meals\":[{\"name\":\"加餐\",\"pct\":150,\"kcal\":300,\"items\":[\"坚果 30g\"]}]"
                + "}";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("DIET", json));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> result = aiPlanService.adopt(3L, 1L);

        assertEquals(1, result.get("added"));
        ArgumentCaptor<Diet> captor = ArgumentCaptor.forClass(Diet.class);
        verify(dietMapper).insert(captor.capture());
        Diet diet = captor.getValue();
        assertEquals(100.0, diet.getProtein(), 0.001);
        assertEquals("加餐", diet.getMealType());
    }

    @Test
    @DisplayName("运动方案当天是休息日时返回 added=0 且不写入记录")
    void adopt_sportRestDay_returnsZeroAdded() {
        String json = "{\"days\":[{\"day\":\"" + weekDay()
                + "\",\"text\":\"休息日拉伸放松\",\"minutes\":0,\"kcal\":0}]}";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("SPORT", json));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> result = aiPlanService.adopt(3L, 1L);

        assertEquals(0, result.get("added"));
        assertTrue(result.get("message").toString().contains("休息日"));
        verify(sportMapper, never()).insert(any());
        verify(adoptMapper, never()).insert(any(AiPlanAdopt.class));
    }

    @Test
    @DisplayName("运动方案当天有安排时按结构里的分钟数与热量写入记录")
    void adopt_sportActiveDay_insertsSportRecord() {
        String json = "{\"days\":[{\"day\":\"" + weekDay()
                + "\",\"text\":\"有氧：快走或慢跑，约 45 分钟，消耗约 300 kcal\","
                + "\"minutes\":45,\"kcal\":300}]}";
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("SPORT", json));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> result = aiPlanService.adopt(3L, 1L);

        assertEquals(1, result.get("added"));
        ArgumentCaptor<Sport> captor = ArgumentCaptor.forClass(Sport.class);
        verify(sportMapper).insert(captor.capture());
        Sport sport = captor.getValue();
        assertEquals(45, sport.getDuration());
        assertEquals(300.0, sport.getConsumeCalorie(), 0.001);
        assertEquals("有氧", sport.getSportType());
        assertEquals(LocalDate.now(), sport.getRecordDate());
        verify(adoptMapper).insert(any(AiPlanAdopt.class));
    }

    @Test
    @DisplayName("旧方案没有 plan_json 时提示重新生成")
    void adopt_legacyPlanWithoutStruct_throws() {
        when(aiPlanMapper.selectById(3L)).thenReturn(plan("DIET", null));
        when(adoptMapper.selectCount(any())).thenReturn(0L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> aiPlanService.adopt(3L, 1L));

        assertTrue(ex.getMessage().contains("重新生成"));
        verify(dietMapper, never()).insert(any(Diet.class));
    }

    @Test
    @DisplayName("生成方案时把 Python 返回的 plan 结构一起落库")
    void generate_savesPlanStruct() {
        when(healthRecordService.getByUserId(1L)).thenReturn(new HealthRecord());
        when(aiHttpUtil.postAi(eq("/rag/plan/diet"), any())).thenReturn(Map.of(
                "answer", "方案正文",
                "plan", Map.of("meals", List.of(Map.of("name", "早餐")))));

        aiPlanService.generate("diet", "备注", 1L);

        ArgumentCaptor<AiPlan> captor = ArgumentCaptor.forClass(AiPlan.class);
        verify(aiPlanMapper).insert(captor.capture());
        String planJson = captor.getValue().getPlanJson();
        assertNotNull(planJson);
        assertTrue(planJson.contains("早餐"));
    }
}
