package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.entity.HealthRecord;
import com.fitness.fitness.entity.Sport;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.HealthRecordMapper;
import com.fitness.fitness.mapper.SportMapper;
import com.fitness.fitness.vo.CalorieCalcVO;
import com.fitness.fitness.vo.SportStreakVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 运动热量计算与连续打卡统计测试
 */
@ExtendWith(MockitoExtension.class)
class SportServiceImplTest {

    @Mock
    private SportMapper sportMapper;
    @Mock
    private HealthRecordMapper healthRecordMapper;
    @InjectMocks
    private SportServiceImpl sportService;

    private Sport sportOn(LocalDate date) {
        Sport sport = new Sport();
        sport.setRecordDate(date);
        return sport;
    }

    @Test
    void calcCalorie_usesWeightFromHealthRecord() {
        HealthRecord record = new HealthRecord();
        record.setWeight(70.0);
        when(healthRecordMapper.selectOne(any())).thenReturn(record);

        CalorieCalcVO vo = sportService.calcCalorie("跑步", 30, 1L);

        // MET 8.3 × 3.5 × 70 / 200 × 30 = 305.025，保留一位小数
        assertEquals(305.0, vo.getCalorie());
        assertEquals(70.0, vo.getWeight());
        assertTrue(vo.getNote().contains("70.0kg"));
        assertFalse(vo.getNote().contains("估算"));
    }

    @Test
    void calcCalorie_withoutHealthRecord_estimatesBy60kg() {
        when(healthRecordMapper.selectOne(any())).thenReturn(null);

        CalorieCalcVO vo = sportService.calcCalorie("快走", 30, 1L);

        // MET 3.8 × 3.5 × 60 / 200 × 30 = 119.7
        assertEquals(119.7, vo.getCalorie());
        assertEquals(60.0, vo.getWeight());
        assertTrue(vo.getNote().contains("估算"));
    }

    @Test
    void calcCalorie_invalidMinutes_throws() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> sportService.calcCalorie("跑步", 0, 1L));
        assertEquals("运动时长必须大于 0", ex.getMessage());
    }

    @Test
    void calcCalorie_unknownActivity_throws() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> sportService.calcCalorie("翼装飞行", 30, 1L));
        assertEquals("暂不支持该运动项目，请从列表中选择", ex.getMessage());
    }

    @Test
    void streak_withThreeConsecutiveDays_countsCurrentAndBest() {
        LocalDate today = LocalDate.now();
        when(sportMapper.selectList(any())).thenReturn(List.of(
                sportOn(today),
                sportOn(today.minusDays(1)),
                sportOn(today.minusDays(2))));

        SportStreakVO vo = sportService.streak(1L);

        assertEquals(3, vo.getCurrentStreak());
        assertEquals(3, vo.getBestStreak());
        assertEquals(3, vo.getTotalDays());
        assertEquals(3, vo.getWeekDone());
        assertTrue(vo.getTodayDone());
        assertEquals(7, vo.getWeek().size());
        assertEquals("今天", vo.getWeek().get(6).getLabel());
        assertNotNull(vo.getReminder());
    }

    @Test
    void streak_todayNotChecked_countsUntilYesterday() {
        LocalDate today = LocalDate.now();
        when(sportMapper.selectList(any())).thenReturn(List.of(
                sportOn(today.minusDays(1)),
                sportOn(today.minusDays(2))));

        SportStreakVO vo = sportService.streak(1L);

        assertEquals(2, vo.getCurrentStreak());
        assertEquals(2, vo.getBestStreak());
        assertEquals(2, vo.getWeekDone());
        assertFalse(vo.getTodayDone());
        assertTrue(vo.getReminder().contains("连续打卡 2 天"));
    }

    @Test
    void streak_withGap_findsBestHistoricalStreak() {
        LocalDate today = LocalDate.now();
        when(sportMapper.selectList(any())).thenReturn(List.of(
                sportOn(today),
                sportOn(today.minusDays(3)),
                sportOn(today.minusDays(4)),
                sportOn(today.minusDays(5))));

        SportStreakVO vo = sportService.streak(1L);

        assertEquals(1, vo.getCurrentStreak());
        assertEquals(3, vo.getBestStreak());
        assertEquals(4, vo.getTotalDays());
        assertEquals(4, vo.getWeekDone());
    }
}
