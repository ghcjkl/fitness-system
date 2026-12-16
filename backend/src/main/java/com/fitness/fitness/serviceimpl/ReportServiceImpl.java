package com.fitness.fitness.serviceimpl;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fitness.fitness.entity.HealthRecord;
import com.fitness.fitness.entity.MedicalReport;
import com.fitness.fitness.entity.ReportAnalysis;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.MedicalReportMapper;
import com.fitness.fitness.mapper.ReportAnalysisMapper;
import com.fitness.fitness.service.HealthRecordService;
import com.fitness.fitness.service.ReportService;
import com.fitness.fitness.util.AiHttpUtil;
import com.fitness.fitness.util.DifyClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class ReportServiceImpl implements ReportService {

    // 存储根目录，服务器可用环境变量 FITNESS_UPLOAD_DIR 覆盖
    @Value("${fitness.upload-dir:D:/fitness_upload/}")
    private String basePath;
    @Value("${fitness.ai.provider:local}")
    private String aiProvider;
    private static final long MAX_SIZE = 10 * 1024 * 1024L;
    private static final Set<String> ALLOWED_TYPES = Set.of("pdf", "jpg", "jpeg", "png");

    @Autowired
    private MedicalReportMapper reportMapper;
    @Autowired
    private ReportAnalysisMapper reportAnalysisMapper;
    @Autowired
    private AiHttpUtil aiHttpUtil;
    @Autowired
    private DifyClient difyClient;
    @Autowired
    private HealthRecordService healthRecordService;

    @Override
    public MedicalReport upload(MultipartFile file, LocalDate reportDate, Long userId) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的体检报告");
        }
        String originalName = file.getOriginalFilename();
        if (originalName == null || !originalName.contains(".")) {
            throw new BusinessException("文件格式不支持");
        }
        String ext = originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase();
        if (!ALLOWED_TYPES.contains(ext)) {
            throw new BusinessException("仅支持 PDF、JPG、JPEG、PNG 格式");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new BusinessException("文件不能超过 10MB");
        }

        // 按用户分目录存储，避免互相覆盖
        String relativeDir = "report/" + userId + "/";
        String root = basePath.endsWith("/") || basePath.endsWith("\\") ? basePath : basePath + "/";
        FileUtil.mkdir(root + relativeDir);
        String fileName = IdUtil.simpleUUID() + "." + ext;
        file.transferTo(new File(root + relativeDir + fileName));

        MedicalReport report = new MedicalReport();
        report.setUserId(userId);
        report.setFileName(originalName);
        report.setFilePath(relativeDir + fileName);
        report.setFileType(ext);
        report.setFileSize(file.getSize());
        report.setReportDate(reportDate);
        // 上传先落 PENDING，OCR 成功后再置 DONE，失败置 FAILED
        report.setStatus("PENDING");
        report.setCreateTime(LocalDateTime.now());
        reportMapper.insert(report);
        // 归档后立即调用本地 OCR；识别失败不影响上传归档，但状态要如实记录
        try {
            applyOcr(report);
        } catch (Exception e) {
            log.warn("体检报告 OCR 识别失败（不影响归档）: {}", e.getMessage());
            MedicalReport failed = new MedicalReport();
            failed.setId(report.getId());
            failed.setStatus("FAILED");
            reportMapper.updateById(failed);
            report.setStatus("FAILED");
        }
        return report;
    }

    @Override
    public List<MedicalReport> list(Long userId) {
        return reportMapper.selectList(Wrappers.<MedicalReport>lambdaQuery()
                .eq(MedicalReport::getUserId, userId)
                .orderByDesc(MedicalReport::getCreateTime)
                .orderByDesc(MedicalReport::getId));
    }

    @Override
    public MedicalReport getDetail(Long id, Long userId) {
        MedicalReport report = reportMapper.selectById(id);
        if (report == null || !report.getUserId().equals(userId)) {
            throw new BusinessException("报告不存在或无权查看");
        }
        return report;
    }

    @Override
    public Resource download(Long id, Long userId) {
        MedicalReport report = getDetail(id, userId);
        String root = basePath.endsWith("/") || basePath.endsWith("\\") ? basePath : basePath + "/";
        File file = new File(root + report.getFilePath());
        if (!file.exists()) {
            throw new BusinessException("报告文件不存在");
        }
        return new FileSystemResource(file);
    }

    @Override
    public MedicalReport recognize(Long id, Long userId) {
        MedicalReport report = getDetail(id, userId);
        applyOcr(report);
        return report;
    }

    // 读取归档文件并调用本地 OCR 服务，把识别文本写入 ocr_text。
    private void applyOcr(MedicalReport report) {
        String root = basePath.endsWith("/") || basePath.endsWith("\\") ? basePath : basePath + "/";
        File file = new File(root + report.getFilePath());
        if (!file.exists()) {
            throw new BusinessException("报告文件不存在，无法识别");
        }
        Map<String, Object> result = aiHttpUtil.ocr(FileUtil.readBytes(file), report.getFileName());
        String text = result == null || result.get("text") == null ? "" : result.get("text").toString();
        report.setOcrText(text);
        report.setStatus("DONE");
        reportMapper.updateById(report);
    }

    @Override
    public Map<String, Object> analyze(Long id, Long userId) {
        MedicalReport report = getDetail(id, userId);
        String text = report.getOcrText();
        if (text == null || text.isBlank()) {
            applyOcr(report);
            text = report.getOcrText();
        }
        if (text == null || text.isBlank()) {
            throw new BusinessException("报告没有可解读的文字，请先完成识别");
        }
        HealthRecord record = healthRecordService.getByUserId(userId);
        String question = "请解读我的体检报告：指出异常或需要关注的指标，并结合我的健康档案给出饮食、运动和生活建议。"
                + "报告信息已完整，请直接输出解读结果，不要追问。\n体检报告内容：\n" + text;

        String answer = null;
        String engine = "local-rag";
        // provider=dify 且已配置 Key 时才走 Dify，否则直接使用本地 RAG + LLM
        if ("dify".equalsIgnoreCase(aiProvider) && difyClient.isConfigured()) {
            try {
                Map<String, Object> difyResult = difyClient.chat(question, record, text, "", userId);
                Object value = difyResult == null ? null : difyResult.get("answer");
                if (value != null && !value.toString().isBlank()) {
                    answer = value.toString();
                    engine = "dify-chatflow";
                }
            } catch (Exception e) {
                log.warn("Dify 报告解读失败，回退本地 RAG: {}", e.getMessage());
            }
        }
        if (answer == null) {
            Map<String, Object> param = new HashMap<>();
            param.put("question", question);
            param.put("health", record);
            Map<String, Object> aiResult = aiHttpUtil.chatAi(param);
            Object value = aiResult == null ? null : aiResult.get("answer");
            if (value == null || value.toString().isBlank()) {
                throw new BusinessException("AI 解读失败，请稍后重试");
            }
            answer = value.toString();
        }

        // 每次解读都留档，便于回看
        saveAnalysis(userId, report, answer);
        Map<String, Object> result = new HashMap<>();
        result.put("answer", answer);
        result.put("engine", engine);
        return result;
    }

    private void saveAnalysis(Long userId, MedicalReport report, String content) {
        ReportAnalysis analysis = new ReportAnalysis();
        analysis.setUserId(userId);
        analysis.setReportId(report.getId());
        analysis.setReportName(report.getFileName());
        analysis.setContent(content);
        analysis.setCreateTime(LocalDateTime.now());
        reportAnalysisMapper.insert(analysis);
    }

    @Override
    public List<ReportAnalysis> analysisHistory(Long userId) {
        return reportAnalysisMapper.selectList(Wrappers.<ReportAnalysis>lambdaQuery()
                .eq(ReportAnalysis::getUserId, userId)
                .orderByDesc(ReportAnalysis::getId)
                .last("LIMIT 30"));
    }

    @Override
    public void deleteAnalysis(Long id, Long userId) {
        int removed = reportAnalysisMapper.delete(Wrappers.<ReportAnalysis>lambdaQuery()
                .eq(ReportAnalysis::getId, id)
                .eq(ReportAnalysis::getUserId, userId));
        if (removed == 0) {
            throw new BusinessException("解读记录不存在或无权删除");
        }
    }

    @Override
    public void delete(Long id, Long userId) {
        MedicalReport report = getDetail(id, userId);
        reportMapper.deleteById(id);
        // 磁盘文件删除失败不影响归档记录清理
        String root = basePath.endsWith("/") || basePath.endsWith("\\") ? basePath : basePath + "/";
        FileUtil.del(new File(root + report.getFilePath()));
    }
}
