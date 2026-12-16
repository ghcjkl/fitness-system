package com.fitness.fitness.config;

import com.fitness.fitness.interceptor.AdminInterceptor;
import com.fitness.fitness.interceptor.AdminLogInterceptor;
import com.fitness.fitness.interceptor.JwtInterceptor;
import com.fitness.fitness.interceptor.ReportFileGuardInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${fitness.upload-dir:D:/fitness_upload/}")
    private String uploadDir;

    private final JwtInterceptor jwtInterceptor;
    private final AdminInterceptor adminInterceptor;
    private final AdminLogInterceptor adminLogInterceptor;
    private final ReportFileGuardInterceptor reportFileGuardInterceptor;

    public WebConfig(JwtInterceptor jwtInterceptor, AdminInterceptor adminInterceptor,
                     AdminLogInterceptor adminLogInterceptor,
                     ReportFileGuardInterceptor reportFileGuardInterceptor) {
        this.jwtInterceptor = jwtInterceptor;
        this.adminInterceptor = adminInterceptor;
        this.adminLogInterceptor = adminLogInterceptor;
        this.reportFileGuardInterceptor = reportFileGuardInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/**")
                // 路径匹配不含 context-path，静态图片与登录注册无需登录
                .excludePathPatterns("/user/login", "/user/register", "/upload/**");
        registry.addInterceptor(adminInterceptor)
                // 知识库属于管理功能，接口层同样校验管理员，避免只靠前端隐藏入口
                .addPathPatterns("/admin/**", "/ai/knowledge/**");
        registry.addInterceptor(adminLogInterceptor)
                .addPathPatterns("/admin/**", "/ai/knowledge/**");
        // 新报告已存到 fitness.report-dir 独立目录；这里继续拦截历史数据在 /upload/report/** 的静态直链
        registry.addInterceptor(reportFileGuardInterceptor)
                .addPathPatterns("/upload/report/**");
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String dir = uploadDir.endsWith("/") || uploadDir.endsWith("\\") ? uploadDir : uploadDir + "/";
        registry.addResourceHandler("/upload/**")
                .addResourceLocations("file:" + dir);
    }
}
