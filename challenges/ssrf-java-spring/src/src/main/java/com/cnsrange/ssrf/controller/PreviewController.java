package com.cnsrange.ssrf.controller;

import com.cnsrange.ssrf.service.PreviewService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 链接预览接口：正常功能是抓取网页标题与正文摘要。
 * 教学漏洞点：url 参数原样交给服务端抓取器，不限制主机、端口或协议（仅排除 file），
 * 因而可访问内网服务，配合 gopher 读取 Redis 中的 Flag。
 */
@RestController
@RequestMapping("/api")
public class PreviewController {

    private static final int MAX_URL_LENGTH = 4096;

    private final PreviewService previewService;

    public PreviewController(PreviewService previewService) {
        this.previewService = previewService;
    }

    @GetMapping("/preview")
    public ResponseEntity<Map<String, Object>> preview(
            @RequestParam(name = "url", required = false) String url) {
        if (url == null || url.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "status", "获取失败",
                    "title", "链接预览",
                    "content", "",
                    "error", "请输入要预览的链接"
            ));
        }
        String normalized = url.trim();
        if (normalized.length() > MAX_URL_LENGTH) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "status", "获取失败",
                    "title", "链接预览",
                    "content", "",
                    "error", "链接过长，请缩短后重试"
            ));
        }
        return ResponseEntity.ok(previewService.preview(normalized));
    }
}
