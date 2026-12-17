package com.fitness.fitness.serviceimpl;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.fitness.fitness.entity.MedicalReport;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.mapper.MedicalReportMapper;
import com.fitness.fitness.util.UploadFileUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReportStorageTest {
    private static final long REPORT_ID = 3L;
    private static final long USER_ID = 7L;

    @TempDir
    Path directory;
    @Mock
    MedicalReportMapper reportMapper;
    @Mock
    PlatformTransactionManager transactionManager;
    @Spy
    UploadFileUtil uploadFileUtil = new UploadFileUtil();
    @InjectMocks
    ReportServiceImpl service;
    ReportDeletionRecovery recovery;

    @BeforeEach
    void configureStorage() {
        ReflectionTestUtils.setField(service, "reportDir", directory.resolve("private").toString());
        ReflectionTestUtils.setField(uploadFileUtil, "basePath", directory.resolve("uploads").toString());
        recovery = new ReportDeletionRecovery(reportMapper, uploadFileUtil,
                directory.resolve("private").toString(), transactionManager);
        ReflectionTestUtils.setField(service, "deletionRecovery", recovery);
    }

    @Test
    void failedInsertRemovesUploadedFile() throws Exception {
        when(reportMapper.insert(any(MedicalReport.class))).thenThrow(new IllegalStateException("database error"));
        var file = new MockMultipartFile("file", "report.jpg", "image/jpeg", new byte[]{1});
        assertThrows(IllegalStateException.class, () -> service.upload(file, null, USER_ID));
        try (var paths = Files.list(directory.resolve("private/7"))) {
            assertEquals(0, paths.count());
        }
    }

    @Test
    void failedDeleteRestoresLegacyFile() throws Exception {
        Path original = prepareReport(true);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(reportMapper.deleteById(REPORT_ID)).thenThrow(new IllegalStateException("database error"));

        TransactionSynchronizationManager.initSynchronization();
        try {
            assertThrows(IllegalStateException.class, () -> service.delete(REPORT_ID, USER_ID));
            assertFalse(Files.exists(original));
            finishTransaction(TransactionSynchronization.STATUS_ROLLED_BACK);
            assertEquals("report", Files.readString(original));
            assertFalse(Files.exists(staged(original)));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void committedDeleteRemovesStagedFile() throws Exception {
        Path original = prepareReport(false);
        when(reportMapper.deleteById(REPORT_ID)).thenReturn(1);

        TransactionSynchronizationManager.initSynchronization();
        try {
            service.delete(REPORT_ID, USER_ID);
            assertTrue(Files.exists(staged(original)));
            finishTransaction(TransactionSynchronization.STATUS_COMMITTED);
            assertFalse(Files.exists(original));
            assertFalse(Files.exists(staged(original)));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void failedFileMoveDoesNotDeleteDatabaseRecord() throws Exception {
        Path original = prepareReport(false);
        Files.createDirectory(staged(original));
        assertThrows(BusinessException.class, () -> service.delete(REPORT_ID, USER_ID));
        assertEquals("report", Files.readString(original));
        verify(reportMapper, never()).deleteById(REPORT_ID);
    }

    @Test
    void recoveryCleansCommittedDeletionAndRestoresUncommittedLegacyDeletion() throws Exception {
        Path original = createReportFile("uploads", "report/7/sample.jpg");
        MedicalReport existing = reportAt("report/7/sample.jpg");
        Files.move(original, staged(original));
        Path orphan = directory.resolve("private/7/deleted.jpg.deleting-4");
        Files.createDirectories(orphan.getParent());
        Files.writeString(orphan, "deleted report");
        Path unrelated = Files.writeString(orphan.resolveSibling("notes.txt"), "keep");

        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        // The private directory is scanned before the legacy directory.
        when(reportMapper.selectOne(any(Wrapper.class))).thenReturn(null, existing);
        recovery.recoverPendingDeletions();
        recovery.recoverPendingDeletions();

        assertFalse(Files.exists(orphan));
        assertFalse(Files.exists(staged(original)));
        assertEquals("report", Files.readString(original));
        assertEquals("keep", Files.readString(unrelated));
    }

    @Test
    void recoveryRetainsStagedFileWhenDatabaseUnavailableThenRetries() throws Exception {
        Path stagedFile = directory.resolve("private/7/deleted.jpg.deleting-4");
        Files.createDirectories(stagedFile.getParent());
        Files.writeString(stagedFile, "report");
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(reportMapper.selectOne(any(Wrapper.class)))
                .thenThrow(new IllegalStateException("database unavailable")).thenReturn(null);

        recovery.recoverPendingDeletions();
        assertEquals("report", Files.readString(stagedFile));
        recovery.recoverPendingDeletions();
        assertFalse(Files.exists(stagedFile));
    }

    private Path prepareReport(boolean legacy) throws Exception {
        String relative = legacy ? "report/7/sample.jpg" : "7/sample.jpg";
        when(reportMapper.selectOne(any(Wrapper.class))).thenReturn(reportAt(relative));
        return createReportFile(legacy ? "uploads" : "private", relative);
    }

    private Path createReportFile(String root, String relative) throws Exception {
        Path original = directory.resolve(root).resolve(relative);
        Files.createDirectories(original.getParent());
        Files.writeString(original, "report");
        return original;
    }

    private MedicalReport reportAt(String relative) {
        MedicalReport report = new MedicalReport();
        report.setId(REPORT_ID);
        report.setUserId(USER_ID);
        report.setFilePath(relative);
        return report;
    }

    private Path staged(Path original) {
        return original.resolveSibling(original.getFileName() + ".deleting-" + REPORT_ID);
    }

    private void finishTransaction(int status) {
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(status));
    }
}
