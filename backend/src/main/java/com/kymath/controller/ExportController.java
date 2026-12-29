package com.kymath.controller;

import com.kymath.common.PageResult;
import com.kymath.common.Result;
import com.kymath.security.SecurityUtils;
import com.kymath.service.ExportService;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 学情数据导出（API §3.16）：创建 / 列表 / 轮询 / 一次性令牌下载 / 取消删除。
 */
@RestController
@RequestMapping("/api/export")
public class ExportController {

    private final ExportService exportService;

    public ExportController(ExportService exportService) {
        this.exportService = exportService;
    }

    @PostMapping("/tasks")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        String kind = body == null || body.get("kind") == null ? null : String.valueOf(body.get("kind"));
        Map<String, Object> params = body != null && body.get("params") instanceof Map<?, ?> raw
                ? (Map<String, Object>) raw : null;
        return Result.ok(exportService.create(SecurityUtils.currentUserId(), kind, params));
    }

    @GetMapping("/tasks")
    public Result<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "10") int size) {
        return Result.ok(exportService.list(SecurityUtils.currentUserId(), page, size));
    }

    @GetMapping("/tasks/{taskId}")
    public Result<Map<String, Object>> detail(@PathVariable Long taskId) {
        return Result.ok(exportService.detail(SecurityUtils.currentUserId(), taskId));
    }

    @GetMapping("/tasks/{taskId}/download")
    public ResponseEntity<byte[]> download(@PathVariable Long taskId,
                                           @RequestParam(required = false) String token) {
        ExportService.DownloadFile file = exportService.download(SecurityUtils.currentUserId(), taskId, token);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(file.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(file.filename(), StandardCharsets.UTF_8).build());
        headers.setContentLength(file.bytes().length);
        return new ResponseEntity<>(file.bytes(), headers, HttpStatus.OK);
    }

    @DeleteMapping("/tasks/{taskId}")
    public Result<Void> delete(@PathVariable Long taskId) {
        exportService.delete(SecurityUtils.currentUserId(), taskId);
        return Result.ok(null);
    }
}
