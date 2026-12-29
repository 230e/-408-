package com.kymath.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.kymath.common.BizException;
import com.kymath.common.ErrorCode;
import com.kymath.common.JsonUtils;
import com.kymath.common.PageResult;
import com.kymath.domain.entity.ExportTask;
import com.kymath.domain.entity.KnowledgePoint;
import com.kymath.domain.entity.Question;
import com.kymath.domain.entity.SysUser;
import com.kymath.domain.entity.UserProfile;
import com.kymath.domain.entity.WrongBook;
import com.kymath.mapper.ExportTaskMapper;
import com.kymath.mapper.KnowledgePointMapper;
import com.kymath.mapper.MasteryMapper;
import com.kymath.mapper.QuestionMapper;
import com.kymath.mapper.SysUserMapper;
import com.kymath.mapper.UserProfileMapper;
import com.kymath.mapper.WrongBookMapper;
import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 学情数据导出（API §3.16）：异步任务落 export_task，文件存本地磁盘，
 * 一次性下载令牌 export:token:{taskId} 24h 过期；日限 export:limit:{uid}:{date} 5 次。
 * 当前为单机同步生成（生成很快），状态机仍按 PENDING → RUNNING → DONE / FAILED 落库。
 */
@Service
public class ExportService {

    private static final Logger log = LoggerFactory.getLogger(ExportService.class);
    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Set<String> KINDS = Set.of("WRONG_BOOK_PDF", "MASTERY_CSV", "REPORT_PDF");
    private static final String[] CJK_FONTS = {
            "C:/Windows/Fonts/simsun.ttc,0",
            "C:/Windows/Fonts/msyh.ttc,0",
            "C:/Windows/Fonts/simhei.ttf",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc,0",
            "/usr/share/fonts/truetype/wqy/wqy-microhei.ttc,0"
    };

    private final ExportTaskMapper taskMapper;
    private final MasteryMapper masteryMapper;
    private final MasteryService masteryService;
    private final WrongBookMapper wrongBookMapper;
    private final QuestionMapper questionMapper;
    private final KnowledgePointMapper kpMapper;
    private final SysUserMapper userMapper;
    private final UserProfileMapper profileMapper;
    private final ReportService reportService;
    private final StringRedisTemplate redis;

    @Value("${app.export.dir:./data/export}")
    private String exportDir;

    @Value("${app.export.daily-limit:5}")
    private int dailyLimit;

    @Value("${app.export.token-ttl-hours:24}")
    private int tokenTtlHours;

    public ExportService(ExportTaskMapper taskMapper, MasteryMapper masteryMapper, MasteryService masteryService,
                         WrongBookMapper wrongBookMapper, QuestionMapper questionMapper, KnowledgePointMapper kpMapper,
                         SysUserMapper userMapper, UserProfileMapper profileMapper, ReportService reportService,
                         StringRedisTemplate redis) {
        this.taskMapper = taskMapper;
        this.masteryMapper = masteryMapper;
        this.masteryService = masteryService;
        this.wrongBookMapper = wrongBookMapper;
        this.questionMapper = questionMapper;
        this.kpMapper = kpMapper;
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.reportService = reportService;
        this.redis = redis;
    }

    public Map<String, Object> create(Long userId, String kind, Map<String, Object> params) {
        if (kind == null || !KINDS.contains(kind)) {
            throw new BizException(ErrorCode.EXPORT_UNSUPPORTED);
        }
        String limitKey = "export:limit:" + userId + ":" + LocalDate.now();
        Long count = redis.opsForValue().increment(limitKey);
        if (count != null && count == 1L) {
            redis.expire(limitKey, 2, TimeUnit.DAYS);
        }
        if (count != null && count > dailyLimit) {
            redis.opsForValue().decrement(limitKey);
            throw new BizException(ErrorCode.EXPORT_TOO_FREQUENT);
        }

        ExportTask task = new ExportTask();
        task.setUserId(userId);
        task.setKind(kind);
        task.setParams(params == null || params.isEmpty() ? null : JsonUtils.toJson(params));
        task.setStatus("PENDING");
        task.setCreatedAt(LocalDateTime.now());
        taskMapper.insert(task);

        task.setStatus("RUNNING");
        taskMapper.updateById(task);
        try {
            Path file = generate(task);
            task.setFilePath(file.toString());
            task.setFileSize((int) Files.size(file));
            task.setExpireAt(LocalDateTime.now().plusHours(tokenTtlHours));
            task.setStatus("DONE");
            taskMapper.updateById(task);
            String token = UUID.randomUUID().toString().replace("-", "");
            redis.opsForValue().set("export:token:" + task.getId(), token, tokenTtlHours, TimeUnit.HOURS);
        } catch (Exception e) {
            log.error("导出任务生成失败 taskId={} kind={}", task.getId(), kind, e);
            task.setStatus("FAILED");
            task.setFilePath(null);
            taskMapper.updateById(task);
        }
        return toMap(task, userId);
    }

    public PageResult<Map<String, Object>> list(Long userId, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 50);
        IPage<ExportTask> result = taskMapper.selectPage(new Page<>(safePage, safeSize),
                Wrappers.<ExportTask>lambdaQuery()
                        .eq(ExportTask::getUserId, userId)
                        .orderByDesc(ExportTask::getCreatedAt)
                        .orderByDesc(ExportTask::getId));
        List<Map<String, Object>> list = new ArrayList<>();
        for (ExportTask task : result.getRecords()) {
            expireIfNeeded(task);
            list.add(toMap(task, userId));
        }
        return PageResult.of(list, result.getTotal(), safePage, safeSize);
    }

    public Map<String, Object> detail(Long userId, Long taskId) {
        ExportTask task = loadOwned(userId, taskId);
        expireIfNeeded(task);
        return toMap(task, userId);
    }

    public DownloadFile download(Long userId, Long taskId, String token) {
        ExportTask task = loadOwned(userId, taskId);
        expireIfNeeded(task);
        if ("EXPIRED".equals(task.getStatus()) || "FAILED".equals(task.getStatus())) {
            throw new BizException(ErrorCode.NOT_FOUND, "导出文件已过期或生成失败，请重新导出");
        }
        if (!"DONE".equals(task.getStatus())) {
            throw new BizException(ErrorCode.STATE_CONFLICT, "导出任务尚未完成");
        }
        String tokenKey = "export:token:" + task.getId();
        String expected = redis.opsForValue().get(tokenKey);
        if (expected == null || token == null || !expected.equals(token)) {
            throw new BizException(ErrorCode.NOT_FOUND, "下载令牌无效或已过期，请重新导出");
        }
        redis.delete(tokenKey);
        Path path = Paths.get(task.getFilePath());
        try {
            byte[] bytes = Files.readAllBytes(path);
            String filename = path.getFileName().toString();
            String contentType = "MASTERY_CSV".equals(task.getKind())
                    ? "text/csv;charset=UTF-8"
                    : "application/pdf";
            return new DownloadFile(filename, contentType, bytes);
        } catch (IOException e) {
            log.error("导出文件读取失败 taskId={}", taskId, e);
            throw new BizException(ErrorCode.NOT_FOUND, "导出文件不存在，请重新导出");
        }
    }

    public void delete(Long userId, Long taskId) {
        ExportTask task = loadOwned(userId, taskId);
        deleteQuietly(task.getFilePath());
        redis.delete("export:token:" + task.getId());
        taskMapper.deleteById(task.getId());
    }

    /**
     * 定时清理：到期 DONE 任务标记 EXPIRED 并删文件；EXPIRED 超 24h 后删记录。
     */
    @Scheduled(fixedDelayString = "${app.export.cleanup-interval-ms:3600000}",
            initialDelayString = "${app.export.cleanup-initial-delay-ms:60000}")
    public void cleanup() {
        LocalDateTime now = LocalDateTime.now();
        List<ExportTask> expiredDone = taskMapper.selectList(Wrappers.<ExportTask>lambdaQuery()
                .eq(ExportTask::getStatus, "DONE")
                .isNotNull(ExportTask::getExpireAt)
                .lt(ExportTask::getExpireAt, now)
                .last("LIMIT 200"));
        for (ExportTask task : expiredDone) {
            task.setStatus("EXPIRED");
            taskMapper.updateById(task);
            deleteQuietly(task.getFilePath());
            redis.delete("export:token:" + task.getId());
        }
        List<ExportTask> oldExpired = taskMapper.selectList(Wrappers.<ExportTask>lambdaQuery()
                .eq(ExportTask::getStatus, "EXPIRED")
                .lt(ExportTask::getExpireAt, now.minusHours(24))
                .last("LIMIT 200"));
        for (ExportTask task : oldExpired) {
            taskMapper.deleteById(task.getId());
        }
    }

    private ExportTask loadOwned(Long userId, Long taskId) {
        ExportTask task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "导出任务不存在");
        }
        if (!Objects.equals(task.getUserId(), userId)) {
            throw new BizException(ErrorCode.FORBIDDEN_RESOURCE);
        }
        return task;
    }

    private void expireIfNeeded(ExportTask task) {
        if ("DONE".equals(task.getStatus()) && task.getExpireAt() != null
                && task.getExpireAt().isBefore(LocalDateTime.now())) {
            task.setStatus("EXPIRED");
            taskMapper.updateById(task);
            deleteQuietly(task.getFilePath());
            redis.delete("export:token:" + task.getId());
        }
    }

    private void deleteQuietly(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(filePath));
        } catch (IOException e) {
            log.warn("删除导出文件失败 path={}", filePath, e);
        }
    }

    private Map<String, Object> toMap(ExportTask task, Long userId) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", task.getId());
        map.put("kind", task.getKind());
        map.put("status", task.getStatus());
        map.put("params", task.getParams() == null ? null
                : JsonUtils.parse(task.getParams(), new TypeReference<Map<String, Object>>() {
                }));
        map.put("fileSize", task.getFileSize());
        map.put("expireAt", task.getExpireAt());
        map.put("createdAt", task.getCreatedAt());
        if (task.getFilePath() != null) {
            map.put("fileName", Paths.get(task.getFilePath()).getFileName().toString());
        }
        if ("DONE".equals(task.getStatus())) {
            map.put("downloadToken", redis.opsForValue().get("export:token:" + task.getId()));
        }
        return map;
    }

    // ---------------------------------------------------------------- 文件生成

    private Path generate(ExportTask task) throws IOException {
        Path dir = Paths.get(exportDir).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        String ext = "MASTERY_CSV".equals(task.getKind()) ? "csv" : "pdf";
        Path file = dir.resolve("export_" + task.getUserId() + "_" + task.getId() + "_"
                + task.getKind().toLowerCase() + "." + ext);
        switch (task.getKind()) {
            case "MASTERY_CSV" -> Files.write(file, buildMasteryCsv(task.getUserId()).getBytes(StandardCharsets.UTF_8));
            case "REPORT_PDF" -> Files.write(file, buildReportPdf(task.getUserId()));
            case "WRONG_BOOK_PDF" -> Files.write(file, buildWrongBookPdf(task.getUserId()));
            default -> throw new BizException(ErrorCode.EXPORT_UNSUPPORTED);
        }
        return file;
    }

    private String buildMasteryCsv(Long userId) {
        int mask = PlanService.examMask(masteryService.examTypeOf(userId));
        List<Map<String, Object>> rows = masteryMapper.selectByUser(userId, mask);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("kp_id,kp_name,path,p,mastery_level,correct_count,attempt_count,last_review_at,review_stage\n");
        for (Map<String, Object> row : rows) {
            sb.append(csv(row.get("kpId"))).append(',')
                    .append(csv(row.get("kpName"))).append(',')
                    .append(csv(row.get("path"))).append(',')
                    .append(csv(row.get("p"))).append(',')
                    .append(csv(row.get("level"))).append(',')
                    .append(csv(row.get("correctCount"))).append(',')
                    .append(csv(row.get("attemptCount"))).append(',')
                    .append(csv(row.get("lastReviewAt"))).append(',')
                    .append(csv(row.get("reviewStage"))).append('\n');
        }
        return sb.toString();
    }

    private String csv(Object value) {
        if (value == null) {
            return "";
        }
        String text = String.valueOf(value);
        if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }

    private byte[] buildReportPdf(Long userId) throws IOException {
        Map<String, Object> weekly = reportService.weekly(userId);
        String examLabel = examLabel(masteryService.examTypeOf(userId));
        SysUser user = userMapper.selectById(userId);
        UserProfile profile = profileMapper.selectById(userId);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BaseFont baseFont = cjkFont();
        Document doc = new Document(PageSize.A4, 48, 48, 54, 54);
        PdfWriter.getInstance(doc, out);
        doc.open();
        doc.add(new Paragraph("数研 · 学情报告", new Font(baseFont, 20)));
        doc.add(new Paragraph("生成时间：" + LocalDateTime.now().format(DT_FMT), new Font(baseFont, 10)));
        String nickname = user == null || user.getNickname() == null ? "同学" : user.getNickname();
        StringBuilder meta = new StringBuilder("用户：").append(nickname)
                .append("　科类：").append(examLabel);
        if (profile != null && profile.getTargetScore() != null) {
            meta.append("　目标：").append(profile.getTargetScore()).append(" 分");
        }
        if (profile != null && profile.getExamDate() != null) {
            long days = Math.max(0, ChronoUnit.DAYS.between(LocalDate.now(), profile.getExamDate()));
            meta.append("　距初试：").append(days).append(" 天");
        }
        doc.add(new Paragraph(meta.toString(), new Font(baseFont, 10)));
        doc.add(new Paragraph(" ", new Font(baseFont, 8)));

        doc.add(new Paragraph("本周概览（近 7 天）", new Font(baseFont, 14)));
        doc.add(new Paragraph("作答次数：" + nvl(weekly.get("attemptCount")), new Font(baseFont, 11)));
        Object rate = weekly.get("correctRate");
        doc.add(new Paragraph("正确率：" + (rate == null ? "—"
                : ((BigDecimal) rate).multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_UP) + "%"),
                new Font(baseFont, 11)));
        doc.add(new Paragraph("有效刷题量：" + nvl(weekly.get("questionCount")) + " 题", new Font(baseFont, 11)));
        doc.add(new Paragraph("活跃天数：" + nvl(weekly.get("activeDays")) + " 天　连续打卡："
                + nvl(weekly.get("streakDays")) + " 天", new Font(baseFont, 11)));
        Object avg = weekly.get("masteryAvg");
        doc.add(new Paragraph("平均掌握度：" + (avg instanceof BigDecimal b
                ? b.setScale(2, RoundingMode.HALF_UP).toPlainString() : "—")
                + "　已掌握考点（p≥0.70）：" + nvl(weekly.get("masteredKpCount")) + " 个", new Font(baseFont, 11)));
        doc.add(new Paragraph(" ", new Font(baseFont, 8)));

        doc.add(new Paragraph("薄弱考点 Top5", new Font(baseFont, 14)));
        Object weakObj = weekly.get("weakTop5");
        if (weakObj instanceof List<?> weak && !weak.isEmpty()) {
            int index = 1;
            for (Object item : weak) {
                if (item instanceof Map<?, ?> row) {
                    Object p = row.get("p");
                    String pText = p instanceof BigDecimal b ? b.setScale(2, RoundingMode.HALF_UP).toPlainString()
                            : String.valueOf(p);
                    doc.add(new Paragraph(index++ + ". " + row.get("kpName") + "　p = " + pText,
                            new Font(baseFont, 11)));
                }
            }
        } else {
            doc.add(new Paragraph("暂无掌握度记录", new Font(baseFont, 11)));
        }
        doc.add(new Paragraph(" ", new Font(baseFont, 8)));

        doc.add(new Paragraph("本周错因分布", new Font(baseFont, 14)));
        Object distObj = weekly.get("wrongTypeDist");
        if (distObj instanceof List<?> dist && !dist.isEmpty()) {
            for (Object item : dist) {
                if (item instanceof Map<?, ?> row) {
                    doc.add(new Paragraph(row.get("wrongType") + "：" + row.get("cnt") + " 次",
                            new Font(baseFont, 11)));
                }
            }
        } else {
            doc.add(new Paragraph("本周暂无错因记录", new Font(baseFont, 11)));
        }
        doc.add(new Paragraph(" ", new Font(baseFont, 8)));
        doc.add(new Paragraph("说明：数值与规则由服务端模板直接渲染；模考只做诊断，不计入掌握度。",
                new Font(baseFont, 9)));
        doc.close();
        return out.toByteArray();
    }

    private byte[] buildWrongBookPdf(Long userId) throws IOException {
        List<WrongBook> wrongBooks = wrongBookMapper.selectList(Wrappers.<WrongBook>lambdaQuery()
                .eq(WrongBook::getUserId, userId)
                .eq(WrongBook::getCleared, 0)
                .orderByDesc(WrongBook::getLastWrongAt));
        Set<Long> qIds = wrongBooks.stream().map(WrongBook::getQuestionId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Question> questions = new HashMap<>();
        if (!qIds.isEmpty()) {
            for (Question q : questionMapper.selectBatchIds(qIds)) {
                questions.put(q.getId(), q);
            }
        }
        Set<Long> kpIds = wrongBooks.stream().map(WrongBook::getKpId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, KnowledgePoint> kps = new HashMap<>();
        if (!kpIds.isEmpty()) {
            for (KnowledgePoint kp : kpMapper.selectBatchIds(kpIds)) {
                kps.put(kp.getId(), kp);
            }
        }
        SysUser user = userMapper.selectById(userId);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        BaseFont baseFont = cjkFont();
        Document doc = new Document(PageSize.A4, 48, 48, 54, 54);
        PdfWriter.getInstance(doc, out);
        doc.open();
        doc.add(new Paragraph("数研 · 错题本导出", new Font(baseFont, 20)));
        String nickname = user == null || user.getNickname() == null ? "同学" : user.getNickname();
        doc.add(new Paragraph("用户：" + nickname + "　生成时间：" + LocalDateTime.now().format(DT_FMT)
                + "　共 " + wrongBooks.size() + " 题", new Font(baseFont, 10)));
        doc.add(new Paragraph(" ", new Font(baseFont, 8)));
        if (wrongBooks.isEmpty()) {
            doc.add(new Paragraph("错题本为空，继续保持。", new Font(baseFont, 11)));
        }
        int index = 1;
        for (WrongBook wb : wrongBooks) {
            Question q = questions.get(wb.getQuestionId());
            KnowledgePoint kp = kps.get(wb.getKpId());
            String title = q == null ? ("题目 #" + wb.getQuestionId())
                    : (q.getSourceCode() + " · " + qTypeLabel(q.getQType()));
            doc.add(new Paragraph(index++ + ". " + title, new Font(baseFont, 12)));
            StringBuilder info = new StringBuilder();
            if (kp != null) {
                info.append("考点：").append(kp.getName()).append("　");
            }
            info.append("错因：").append(wb.getWrongType() == null ? "—" : wb.getWrongType())
                    .append("　复习次数：").append(wb.getReviewCount() == null ? 0 : wb.getReviewCount());
            doc.add(new Paragraph(info.toString(), new Font(baseFont, 10)));
            if (q != null) {
                doc.add(new Paragraph("题干：" + clip(q.getStem(), 220), new Font(baseFont, 10)));
                doc.add(new Paragraph("答案：" + clip(q.getAnswer(), 160), new Font(baseFont, 10)));
            }
            doc.add(new Paragraph(" ", new Font(baseFont, 6)));
        }
        doc.add(new Paragraph("说明：仅导出本人数据；文件走一次性下载令牌，默认 24 小时过期。",
                new Font(baseFont, 9)));
        doc.close();
        return out.toByteArray();
    }

    private BaseFont cjkFont() {
        for (String path : CJK_FONTS) {
            try {
                if (path.contains(",")) {
                    String file = path.substring(0, path.indexOf(','));
                    if (!Files.exists(Paths.get(file))) {
                        continue;
                    }
                    return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
                }
                if (Files.exists(Paths.get(path))) {
                    return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED);
                }
            } catch (Exception ignored) {
                // 尝试下一个候选字体
            }
        }
        try {
            return BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false);
        } catch (Exception e) {
            throw new IllegalStateException("无法初始化 PDF 字体", e);
        }
    }

    private String clip(String text, int max) {
        if (text == null) {
            return "—";
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        return flat.length() <= max ? flat : flat.substring(0, max) + "…";
    }

    private String qTypeLabel(Integer qType) {
        if (qType == null) {
            return "题目";
        }
        return switch (qType) {
            case 1 -> "选择题";
            case 2 -> "填空题";
            default -> "解答题";
        };
    }

    private String examLabel(String examType) {
        if (examType == null) {
            return "数学一";
        }
        return switch (examType) {
            case "NUM2" -> "数学二";
            case "NUM3" -> "数学三";
            default -> "数学一";
        };
    }

    private String nvl(Object value) {
        return value == null ? "0" : String.valueOf(value);
    }

    public record DownloadFile(String filename, String contentType, byte[] bytes) {
    }
}
