package com.fitness.fitness.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fitness.fitness.entity.News;
import com.fitness.fitness.exception.BusinessException;
import com.fitness.fitness.service.NewsService;
import com.fitness.fitness.util.UploadFileUtil;
import com.fitness.fitness.vo.Result;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * 管理端资讯维护接口，受 AdminInterceptor 保护
 */
@Validated
@RestController
@RequestMapping("/admin/news")
public class AdminNewsController {

    private static final List<String> COVER_SUFFIX = List.of(".jpg", ".jpeg", ".png", ".webp");

    @Autowired
    private NewsService newsService;

    @Autowired
    private UploadFileUtil uploadFileUtil;

    /**
     * 资讯分页（含已下架）
     */
    @GetMapping("/page")
    public Result<Page<News>> page(@RequestParam(defaultValue = "1") @Min(value = 1, message = "页码不能小于 1") @Max(value = 100000, message = "页码过大") Long pageNum,
                                   @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页条数不能小于 1") @Max(value = 100, message = "每页条数不能超过 100") Long pageSize,
                                   @RequestParam(required = false) String keyword,
                                   @RequestParam(required = false) Integer status) {
        return Result.success(newsService.page(pageNum, pageSize, keyword, status));
    }

    /**
     * 新增资讯
     */
    @PostMapping
    public Result<Void> create(@RequestBody News news) {
        newsService.create(news);
        return Result.success(null, "发布成功");
    }

    /**
     * 修改资讯
     */
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody News news) {
        newsService.update(id, news);
        return Result.success(null, "保存成功");
    }

    /**
     * 删除资讯
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        newsService.delete(id);
        return Result.success(null, "删除成功");
    }

    /**
     * 上传封面图
     */
    @PostMapping("/cover")
    public Result<String> uploadCover(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择封面图片");
        }
        String name = file.getOriginalFilename();
        String suffix = StringUtils.hasText(name) && name.contains(".")
                ? name.substring(name.lastIndexOf(".")).toLowerCase(Locale.ROOT) : "";
        if (!COVER_SUFFIX.contains(suffix)) {
            throw new BusinessException("封面仅支持 jpg / png / webp 格式");
        }
        try {
            return Result.success(uploadFileUtil.uploadImg(file));
        } catch (IOException e) {
            throw new BusinessException("封面上传失败");
        }
    }
}
