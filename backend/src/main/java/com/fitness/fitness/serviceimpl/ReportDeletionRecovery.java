package com.fitness.fitness.serviceimpl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fitness.fitness.entity.MedicalReport;
import com.fitness.fitness.mapper.MedicalReportMapper;
import com.fitness.fitness.util.UploadFileUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.regex.Pattern;

@Slf4j
@Component
@EnableScheduling
class ReportDeletionRecovery {
    private static final String STAGING_SUFFIX = ".deleting-";
    private static final Pattern STAGED_NAME =
            Pattern.compile("(.+)" + Pattern.quote(STAGING_SUFFIX) + "([1-9][0-9]{0,18})");

    private final MedicalReportMapper reportMapper;
    private final UploadFileUtil uploadFiles;
    private final String reportDir;
    private final TransactionTemplate transaction;

    ReportDeletionRecovery(MedicalReportMapper reportMapper, UploadFileUtil uploadFiles,
                           @Value("${fitness.report-dir:D:/fitness_report/}") String reportDir,
                           PlatformTransactionManager transactionManager) {
        this.reportMapper = reportMapper;
        this.uploadFiles = uploadFiles;
        this.reportDir = reportDir;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Scheduled(initialDelayString = "${fitness.report-recovery.initial-delay-ms:10000}",
            fixedDelayString = "${fitness.report-recovery.interval-ms:300000}")
    public void recoverPendingDeletions() {
        scan(Path.of(reportDir), 3);
        scan(uploadFiles.resolve("report").toPath(), 2);
    }

    static Path stagedPath(Path original, Long reportId) {
        return original.resolveSibling(original.getFileName() + STAGING_SUFFIX + reportId);
    }

    private void scan(Path root, int depth) {
        if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        // Files.find does not follow directory links by default. Reject a linked root too.
        if (Files.isSymbolicLink(root)) {
            log.warn("跳过链接指向的报告恢复目录");
            return;
        }
        try (var files = Files.find(root, depth, (path, attrs) -> attrs.isRegularFile())) {
            files.forEach(this::recoverStagedFile);
        } catch (IOException | UncheckedIOException e) {
            log.warn("无法扫描报告暂存目录，稍后重试", e);
        }
    }

    private void recoverStagedFile(Path staged) {
        var name = STAGED_NAME.matcher(staged.getFileName().toString());
        if (!name.matches()) {
            return;
        }
        long reportId;
        try {
            reportId = Long.parseLong(name.group(2));
        } catch (NumberFormatException e) {
            return;
        }
        reconcile(reportId, staged.resolveSibling(name.group(1)), staged);
    }

    void reconcile(Long reportId, Path original, Path staged) {
        try {
            transaction.executeWithoutResult(status -> {
                // 与正常删除使用同一行锁，避免依据尚未提交的删除结果清理文件。
                MedicalReport report = reportMapper.selectOne(Wrappers.<MedicalReport>lambdaQuery()
                        .eq(MedicalReport::getId, reportId)
                        .last("FOR UPDATE"));
                if (!Files.isRegularFile(staged, LinkOption.NOFOLLOW_LINKS)) {
                    return;
                }
                reconcileFile(reportId, report, original, staged);
            });
        } catch (RuntimeException e) {
            log.warn("报告暂存文件恢复失败，稍后重试: reportId={}", reportId, e);
        }
    }

    private void reconcileFile(Long reportId, MedicalReport report, Path original, Path staged) {
        try {
            if (report == null) {
                Files.deleteIfExists(staged);
                return;
            }
            if (!matchesReportPath(report, original) || !Files.notExists(original, LinkOption.NOFOLLOW_LINKS)) {
                log.warn("报告暂存文件与现有归档冲突，保留暂存文件: reportId={}", reportId);
                return;
            }
            Files.move(staged, original);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean matchesReportPath(MedicalReport report, Path original) {
        String relativePath = report.getFilePath();
        Path actual = original.toAbsolutePath().normalize();
        Path current = uploadFiles.resolve(reportDir, relativePath).toPath().toAbsolutePath().normalize();
        if (actual.equals(current)) {
            return true;
        }
        Path legacy = uploadFiles.resolve(relativePath).toPath().toAbsolutePath().normalize();
        Path legacyRoot = uploadFiles.resolve("report").toPath().toAbsolutePath().normalize();
        return actual.startsWith(legacyRoot) && actual.equals(legacy);
    }
}
