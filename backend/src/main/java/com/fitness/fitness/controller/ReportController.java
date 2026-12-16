package com.fitness.fitness.controller;

import com.fitness.fitness.entity.MedicalReport;
import com.fitness.fitness.entity.ReportAnalysis;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.service.ReportService;
import com.fitness.fitness.vo.Result;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/report")
public class ReportController {

    @Autowired
    private ReportService reportService;

    /**
     * 上传体检报告（可选填体检日期）
     */
    @PostMapping("/upload")
    public Result<MedicalReport> upload(@RequestParam("file") MultipartFile file,
                                        @RequestParam(required = false) String reportDate,
                                        HttpServletRequest request) throws IOException {
        Long userId = (Long) request.getAttribute("loginUserId");
        LocalDate date = null;
        if (reportDate != null && !reportDate.isBlank()) {
            try {
                date = LocalDate.parse(reportDate);
            } catch (Exception e) {
                throw new BusinessException("体检日期格式应为 yyyy-MM-dd");
            }
        }
        MedicalReport report = reportService.upload(file, date, userId);
        return Result.success(report, "报告上传成功");
    }

    /**
     * 查询本人全部体检报告
     */
    @GetMapping("/list")
    public Result<List<MedicalReport>> list(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(reportService.list(userId));
    }

    /**
     * 查询报告详情
     */
    @GetMapping("/{id}")
    public Result<MedicalReport> detail(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(reportService.getDetail(id, userId));
    }

    /**
     * 预览/下载报告文件：仅限本人，替代原先 /upload 静态直链
     */
    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> file(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        MedicalReport report = reportService.getDetail(id, userId);
        Resource resource = reportService.download(id, userId);
        MediaType mediaType = MediaTypeFactory.getMediaType(report.getFileName())
                .orElse(MediaType.APPLICATION_OCTET_STREAM);
        String disposition = ContentDisposition.inline()
                .filename(report.getFileName(), StandardCharsets.UTF_8)
                .build().toString();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .body(resource);
    }

    /**
     * 对已归档报告执行 OCR 识别
     */
    @PostMapping("/{id}/ocr")
    public Result<MedicalReport> recognize(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(reportService.recognize(id, userId), "识别完成");
    }

    /**
     * AI 解读体检报告
     */
    @PostMapping("/{id}/analyze")
    public Result<Map<String, Object>> analyze(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(reportService.analyze(id, userId));
    }

    /**
     * AI 解读历史（最近 30 条）
     */
    @GetMapping("/analysis/list")
    public Result<List<ReportAnalysis>> analysisList(HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        return Result.success(reportService.analysisHistory(userId));
    }

    /**
     * 删除一条 AI 解读历史
     */
    @DeleteMapping("/analysis/{id}")
    public Result<Void> deleteAnalysis(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        reportService.deleteAnalysis(id, userId);
        return Result.success(null, "已删除");
    }

    /**
     * 删除报告
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Long userId = (Long) request.getAttribute("loginUserId");
        reportService.delete(id, userId);
        return Result.success(null, "报告已删除");
    }
}
