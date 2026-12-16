package com.fitness.fitness.util;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import com.fitness.fitness.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class UploadFileUtil {

    // 通用图片白名单：头像、饮食、社区、私聊、资讯封面共用
    private static final Set<String> IMAGE_TYPES = Set.of("jpg", "jpeg", "png", "webp", "gif", "bmp");
    private static final long MAX_IMAGE_SIZE = 20 * 1024 * 1024L;

    @Value("${fitness.upload-dir:D:/fitness_upload/}")
    private String basePath;

    /**
     * 统一落盘入口：校验类型与大小后按子目录保存到上传根目录。
     * @param subDir 相对子目录，如 20261216
     * @return 相对路径（不含 /upload 前缀），如 20261216/uuid.png
     */
    public String upload(MultipartFile file, String subDir, Set<String> allowedExts, long maxBytes)
            throws IOException {
        return uploadTo(basePath, file, subDir, allowedExts, maxBytes);
    }

    /**
     * 落盘到指定根目录，供需要独立存放的文件（如体检报告）复用同一套校验逻辑。
     * @param rootDir 磁盘根目录，不会暴露为静态资源
     * @return 相对路径，如 3/uuid.png
     */
    public String uploadTo(String rootDir, MultipartFile file, String subDir,
                           Set<String> allowedExts, long maxBytes) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要上传的文件");
        }
        String originalName = file.getOriginalFilename();
        if (originalName == null || !originalName.contains(".")) {
            throw new BusinessException("文件格式不支持");
        }
        String ext = originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!allowedExts.contains(ext)) {
            throw new BusinessException("仅支持 " + allowedText(allowedExts) + " 格式");
        }
        if (file.getSize() > maxBytes) {
            throw new BusinessException("文件不能超过 " + (maxBytes / 1024 / 1024) + "MB");
        }

        String relativeDir = trimSlash(subDir);
        String dirPath = rootPath(rootDir) + relativeDir + "/";
        FileUtil.mkdir(dirPath);
        String fileName = IdUtil.simpleUUID() + "." + ext;
        file.transferTo(new File(dirPath + fileName));
        return relativeDir + "/" + fileName;
    }

    /**
     * 上传图片文件
     * @param file 前端上传文件
     * @return 文件访问路径
     */
    public String uploadImg(MultipartFile file) throws IOException {
        // 按日期分文件夹存储
        String dateDir = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        return "/upload/" + upload(file, dateDir, IMAGE_TYPES, MAX_IMAGE_SIZE);
    }

    /**
     * 把相对路径还原为上传根目录下的磁盘文件。
     */
    public File resolve(String relativePath) {
        return resolve(basePath, relativePath);
    }

    /**
     * 把相对路径还原为指定根目录下的磁盘文件，供独立目录存储使用。
     */
    public File resolve(String rootDir, String relativePath) {
        return new File(rootPath(rootDir) + trimSlash(relativePath));
    }

    private String rootPath(String dir) {
        return dir.endsWith("/") || dir.endsWith("\\") ? dir : dir + "/";
    }

    private String trimSlash(String dir) {
        String text = dir == null ? "" : dir.trim().replace("\\", "/");
        while (text.startsWith("/")) {
            text = text.substring(1);
        }
        while (text.endsWith("/")) {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }

    private String allowedText(Set<String> allowedExts) {
        return allowedExts.stream().sorted().collect(Collectors.joining("、"));
    }
}
