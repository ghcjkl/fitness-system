package com.fitness.fitness.serviceimpl;

import cn.hutool.core.io.FileUtil;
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
import com.fitness.fitness.util.UploadFileUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.fitness.fitness.serviceimpl.ReportDeletionRecovery.stagedPath;

@Slf4j
@Service
public class ReportServiceImpl implements ReportService {

    // 存储根目录由统一上传工具管理，服务器可用环境变量 FITNESS_UPLOAD_DIR 覆盖
    @Autowired
    private UploadFileUtil uploadFileUtil;
    // 体检报告单独存放，不进入 /upload/** 静态映射，避免文件被直链访问
    @Value("${fitness.report-dir:D:/fitness_report/}")
    private String reportDir;
    @Value("${fitness.ai.provider:local}")
    private String aiProvider;
    private static final long MAX_SIZE = 10 * 1024 * 1024L;
    // PDF 无法被 OCR 识别，上传阶段直接拒绝，避免归档后状态永远是 FAILED
    private static final Set<String> ALLOWED_TYPES = Set.of("jpg", "jpeg", "png");

    @Autowired
    private MedicalReportMapper reportMapper;
    @Autowired
    private ReportDeletionRecovery deletionRecovery;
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
        // 按用户分目录存储，避免互相覆盖；类型与大小统一由 UploadFileUtil 校验
        String relativePath = uploadFileUtil.uploadTo(reportDir, file, String.valueOf(userId),
                ALLOWED_TYPES, MAX_SIZE);
        String ext = relativePath.substring(relativePath.lastIndexOf('.') + 1);

        MedicalReport report = new MedicalReport();
        report.setUserId(userId);
        report.setFileName(originalName);
        report.setFilePath(relativePath);
        report.setFileType(ext);
        report.setFileSize(file.getSize());
        report.setReportDate(reportDate);
        // 上传先落 PENDING，OCR 成功后再置 DONE，失败置 FAILED
        report.setStatus("PENDING");
        report.setCreateTime(LocalDateTime.now());
        try {
            if (reportMapper.insert(report) != 1) {
                throw new BusinessException("报告归档失败，请重试");
            }
        } catch (RuntimeException e) {
            Path uploaded = uploadFileUtil.resolve(reportDir, relativePath).toPath();
            try {
                Files.deleteIfExists(uploaded);
            } catch (IOException cleanupError) {
                e.addSuppressed(cleanupError);
                log.error("报告入库失败，无法清理上传文件: {}", relativePath, cleanupError);
            }
            throw e;
        }
        // 归档后立即调用本地 OCR；识别失败不影响上传归档，但状态要如实记录
        try {
            applyOcr(report);
        } catch (Exception e) {
            log.warn("体检报告 OCR 识别失败（不影响归档）: {}", e.getMessage());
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
        File file = readableReportFile(report);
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

    private void applyOcr(MedicalReport report) {
        String text;
        try {
            text = recognizeText(report);
        } catch (RuntimeException e) {
            // 重试失败时保留上次可用的识别结果。
            if (report.getOcrText() == null || report.getOcrText().isBlank()) {
                MedicalReport failed = new MedicalReport();
                failed.setId(report.getId());
                failed.setStatus("FAILED");
                reportMapper.updateById(failed);
                report.setStatus("FAILED");
            }
            throw e;
        }
        report.setOcrText(text);
        report.setStatus("DONE");
        reportMapper.updateById(report);
    }

    private String recognizeText(MedicalReport report) {
        File file = readableReportFile(report);
        if (!file.exists()) {
            throw new BusinessException("报告文件不存在，无法识别");
        }
        Map<String, Object> result = aiHttpUtil.ocr(FileUtil.readBytes(file), report.getFileName());
        if (result == null || result.get("text") == null) {
            throw new BusinessException("OCR 未返回识别结果，请稍后重试");
        }
        return result.get("text").toString();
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
        if (text.codePointCount(0, text.length()) > 65536) {
            throw new BusinessException("报告文字超过 65536 字，请分成较短的报告后再解读");
        }
        HealthRecord record = healthRecordService.getByUserId(userId);
        String question = "请解读上下文中的体检报告，指出需要关注的指标，并结合健康档案给出生活建议。";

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
            param.put("reportText", text);
            param.put("health", record);
            Map<String, Object> aiResult = aiHttpUtil.analyzeReport(param);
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
    @Transactional
    public void delete(Long id, Long userId) {
        MedicalReport report = reportMapper.selectOne(Wrappers.<MedicalReport>lambdaQuery()
                .eq(MedicalReport::getId, id)
                .eq(MedicalReport::getUserId, userId)
                .last("FOR UPDATE"));
        if (report == null) {
            throw new BusinessException("报告不存在或无权删除");
        }

        Path original = resolveReportFile(report);
        Path staged = stagedPath(original, id);
        stageDeletion(original, staged, id);
        if (reportMapper.deleteById(id) != 1) {
            throw new BusinessException("报告删除失败，请重试");
        }
    }

    private void stageDeletion(Path original, Path staged, Long reportId) {
        try {
            if (Files.isRegularFile(original, LinkOption.NOFOLLOW_LINKS)) {
                Files.move(original, staged);
            } else if (!Files.notExists(original, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Expected a regular report file");
            } else if (Files.notExists(staged, LinkOption.NOFOLLOW_LINKS)) {
                // 历史记录对应的文件可能已经被移除，允许清理该记录。
                return;
            } else if (!Files.isRegularFile(staged, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Expected a regular staged report file");
            }
        } catch (IOException e) {
            log.warn("报告文件无法暂存，保留归档记录: reportId={}", reportId, e);
            throw new BusinessException("报告文件暂时无法删除，请稍后重试");
        }

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                try {
                    if (status == STATUS_COMMITTED) {
                        Files.deleteIfExists(staged);
                    } else if (status == STATUS_ROLLED_BACK) {
                        deletionRecovery.reconcile(reportId, original, staged);
                    } else {
                        log.error("报告删除事务结果未知，保留暂存文件: reportId={}", reportId);
                    }
                } catch (IOException e) {
                    log.error("报告删除后的文件处理失败: reportId={}, status={}", reportId, status, e);
                }
            }
        });
    }

    private File readableReportFile(MedicalReport report) {
        Path original = resolveReportFile(report);
        Path staged = stagedPath(original, report.getId());
        // 删除中断后，只要本人仍能查到归档记录，就可以读取已暂存的文件。
        return (Files.isRegularFile(original) || !Files.isRegularFile(staged, LinkOption.NOFOLLOW_LINKS)
                ? original : staged).toFile();
    }

    // 旧记录的 report/ 路径可能仍位于公共上传目录，由静态报告拦截器保护。
    private Path resolveReportFile(MedicalReport report) {
        String filePath = report.getFilePath();
        Path file = uploadFileUtil.resolve(reportDir, filePath).toPath();
        if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)
                || !Files.notExists(stagedPath(file, report.getId()), LinkOption.NOFOLLOW_LINKS)
                || !filePath.replace('\\', '/').replaceFirst("^/+", "").startsWith("report/")) {
            return file;
        }
        return uploadFileUtil.resolve(filePath).toPath();
    }
}
