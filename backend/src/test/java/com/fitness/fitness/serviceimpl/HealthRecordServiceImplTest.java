package com.fitness.fitness.serviceimpl;

import com.fitness.fitness.dto.HealthRecordDTO;
import com.fitness.fitness.entity.HealthHistory;
import com.fitness.fitness.entity.HealthRecord;
import com.fitness.fitness.mapper.HealthHistoryMapper;
import com.fitness.fitness.mapper.HealthRecordMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 健康档案保存与每日体重快照测试
 */
@ExtendWith(MockitoExtension.class)
class HealthRecordServiceImplTest {

    @Mock
    private HealthRecordMapper healthRecordMapper;
    @Mock
    private HealthHistoryMapper healthHistoryMapper;
    @InjectMocks
    private HealthRecordServiceImpl healthRecordService;

    private HealthRecordDTO dto(double weight, double bodyFat) {
        HealthRecordDTO dto = new HealthRecordDTO();
        dto.setAge(24);
        dto.setHeight(175.0);
        dto.setWeight(weight);
        dto.setBodyFat(bodyFat);
        dto.setGender(1);
        dto.setTarget("减脂");
        return dto;
    }

    @Test
    void saveRecord_firstTime_insertsRecordAndSnapshot() {
        when(healthRecordMapper.selectByUserId(1L)).thenReturn(null);
        when(healthHistoryMapper.selectOne(any())).thenReturn(null);

        healthRecordService.saveRecord(dto(65.0, 20.0), 1L);

        ArgumentCaptor<HealthRecord> recordCaptor = ArgumentCaptor.forClass(HealthRecord.class);
        verify(healthRecordMapper).insert(recordCaptor.capture());
        assertEquals(1L, recordCaptor.getValue().getUserId());
        assertEquals(65.0, recordCaptor.getValue().getWeight());
        verify(healthRecordMapper, never()).updateById(any());

        ArgumentCaptor<HealthHistory> historyCaptor = ArgumentCaptor.forClass(HealthHistory.class);
        verify(healthHistoryMapper).insert(historyCaptor.capture());
        assertEquals(65.0, historyCaptor.getValue().getWeight());
        assertEquals(20.0, historyCaptor.getValue().getBodyFat());
        assertEquals(LocalDate.now(), historyCaptor.getValue().getRecordDate());
    }

    @Test
    void saveRecord_existingRecord_updatesRecordAndTodaySnapshot() {
        HealthRecord existing = new HealthRecord();
        existing.setId(9L);
        existing.setUserId(1L);
        when(healthRecordMapper.selectByUserId(1L)).thenReturn(existing);

        HealthHistory todayHistory = new HealthHistory();
        todayHistory.setId(3L);
        todayHistory.setUserId(1L);
        when(healthHistoryMapper.selectOne(any())).thenReturn(todayHistory);

        healthRecordService.saveRecord(dto(60.0, 18.0), 1L);

        verify(healthRecordMapper).updateById(existing);
        assertEquals(60.0, existing.getWeight());
        assertEquals(18.0, existing.getBodyFat());
        verify(healthRecordMapper, never()).insert(any());

        verify(healthHistoryMapper).updateById(todayHistory);
        assertEquals(60.0, todayHistory.getWeight());
        verify(healthHistoryMapper, never()).insert(any());
    }

    @Test
    void getByUserId_returnsMapperResult() {
        HealthRecord record = new HealthRecord();
        record.setUserId(1L);
        record.setWeight(70.0);
        when(healthRecordMapper.selectByUserId(1L)).thenReturn(record);

        HealthRecord result = healthRecordService.getByUserId(1L);

        assertSame(record, result);
    }
}
