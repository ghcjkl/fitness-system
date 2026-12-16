package com.fitness.fitness.interceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 体检报告隐私文件禁止通过静态目录直链访问，
 * 统一走 /report/{id}/file 的本人鉴权下载。
 */
@Component
public class ReportFileGuardInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        response.setContentType("application/json;charset=utf-8");
        response.getWriter().write("{\"code\":404,\"msg\":\"文件不存在\"}");
        return false;
    }
}
