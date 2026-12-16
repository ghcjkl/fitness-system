package com.fitness.fitness.service;

import com.fitness.fitness.entity.MedicalReport;
import com.fitness.fitness.entity.ReportAnalysis;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface ReportService {

    //上传体检报告并归档
    MedicalReport upload(MultipartFile file, LocalDate reportDate, Long userId) throws IOException;

    //查询本人全部报告，按上传时间倒序
    List<MedicalReport> list(Long userId);

    // 查询报告详情，仅限本人
    MedicalReport getDetail(Long id, Long userId);

    // 读取报告文件，仅限本人；文件不通过静态目录直链暴露
    Resource download(Long id, Long userId);

    // 对已归档报告执行 OCR 识别并保存文本
    MedicalReport recognize(Long id, Long userId);

    // AI 解读报告：结合 OCR 文本与健康档案生成分析与建议
    Map<String, Object> analyze(Long id, Long userId);

    // AI 解读历史（最近 30 条）
    List<ReportAnalysis> analysisHistory(Long userId);

    // 删除一条解读历史
    void deleteAnalysis(Long id, Long userId);

    //删除报告及磁盘文件，仅限本人
    void delete(Long id, Long userId);
}
