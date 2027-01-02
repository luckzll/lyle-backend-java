package com.example.aiapp.service;

import com.example.aiapp.experience.AnalyticsFieldSanitizer;
import com.example.aiapp.experience.GuestWeeklyReportException;
import com.example.aiapp.experience.GuestWeeklyReportLimits;
import com.example.aiapp.experience.GuestWeeklyReportUpstreamException;
import com.example.aiapp.infrastructure.client.AiServiceClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 访客免费生成周报：按 visitorId 在服务端判定一次免费，失败不占用次数。
 * 统计只记成功/失败、访客标识和输入长度，不写纪要或周报正文。
 */
@Service
public class GuestWeeklyReportService {

    private static final Logger log = LoggerFactory.getLogger(GuestWeeklyReportService.class);

    static final String CODE_VISITOR_ID_REQUIRED = "VISITOR_ID_REQUIRED";
    static final String CODE_VISITOR_ID_INVALID = "VISITOR_ID_INVALID";
    static final String CODE_NOTES_REQUIRED = "NOTES_REQUIRED";
    static final String CODE_NOTES_TOO_SHORT = "NOTES_TOO_SHORT";
    static final String CODE_NOTES_TOO_LONG = "NOTES_TOO_LONG";
    static final String CODE_FREE_USED = "GUEST_FREE_GENERATION_USED";
    static final String CODE_IN_PROGRESS = "GUEST_GENERATION_IN_PROGRESS";
    static final String CODE_FAILED = "GUEST_GENERATION_FAILED";
    static final String CODE_INCOMPLETE = "GUEST_GENERATION_INCOMPLETE";

    private final JdbcTemplate jdbc;
    private final AiServiceClient ai;

    public GuestWeeklyReportService(JdbcTemplate jdbc, AiServiceClient ai) {
        this.jdbc = jdbc;
        this.ai = ai;
    }

    public Map<String, Object> quota(String visitorId) {
        String normalized = requireVisitorId(visitorId);
        boolean used = hasSucceeded(normalized) || pythonQuotaUsed(normalized);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("visitorId", normalized);
        body.put("freeGenerationAvailable", !used);
        body.put("remainingFreeGenerations", used ? 0 : 1);
        body.put("used", used);
        body.put("loginRequired", used);
        body.put("minNotesLength", GuestWeeklyReportLimits.MIN_NOTES_LENGTH);
        body.put("maxNotesLength", GuestWeeklyReportLimits.MAX_NOTES_LENGTH);
        return body;
    }

    public Map<String, Object> generate(Map<String, Object> request) {
        if (request == null) {
            throw error(HttpStatus.BAD_REQUEST, CODE_NOTES_REQUIRED, "请贴入一段纪要后再生成。", false, false);
        }
        String visitorId = requireVisitorId(stringValue(request.get("visitorId")));
        String notes = requireNotes(request.get("notes"));
        reserve(visitorId);
        boolean pythonForwarded = false;
        try {
            Map<String, Object> python = ai.generateGuestWeeklyReport(visitorId, notes);
            pythonForwarded = python != null;
            GeneratedReport report = normalizeReport(python);
            markSucceeded(visitorId);
            record(visitorId, "succeeded", notes.length(), null, pythonForwarded);
            log.info(
                    "guest weekly report generated outcome=succeeded guestFree=true visitorId={} inputLength={}",
                    visitorId,
                    notes.length()
            );
            return successBody(visitorId, report);
        } catch (GuestWeeklyReportUpstreamException exception) {
            throw mapUpstream(visitorId, notes.length(), exception);
        } catch (GuestWeeklyReportException exception) {
            releaseReservation(visitorId);
            record(visitorId, "failed", notes.length(), exception.code(), pythonForwarded);
            log.info(
                    "guest weekly report generated outcome=failed guestFree=true visitorId={} inputLength={} errorCode={}",
                    visitorId,
                    notes.length(),
                    exception.code()
            );
            throw exception;
        } catch (RuntimeException exception) {
            releaseReservation(visitorId);
            record(visitorId, "failed", notes.length(), CODE_FAILED, pythonForwarded);
            log.info(
                    "guest weekly report generated outcome=failed guestFree=true visitorId={} inputLength={} errorCode={}",
                    visitorId,
                    notes.length(),
                    CODE_FAILED
            );
            throw error(
                    HttpStatus.BAD_GATEWAY,
                    CODE_FAILED,
                    "周报生成失败，请稍后重试。这次失败不会占用免费次数。",
                    false,
                    false
            );
        }
    }

    private void reserve(String visitorId) {
        LocalDateTime now = LocalDateTime.now();
        try {
            jdbc.update(
                    """
                    INSERT INTO guest_weekly_report_quota (visitor_id, status, reserved_at, succeeded_at, updated_at)
                    VALUES (?, 'reserved', ?, NULL, ?)
                    """,
                    visitorId,
                    Timestamp.valueOf(now),
                    Timestamp.valueOf(now)
            );
            return;
        } catch (DataIntegrityViolationException ignored) {
            // Another request already holds or used this visitor's free generation.
        }
        QuotaRow existing = loadQuota(visitorId);
        if (existing == null) {
            throw error(HttpStatus.CONFLICT, CODE_IN_PROGRESS, "正在生成周报，请稍后再试。这次未完成不会占用免费次数。", false, false);
        }
        if ("succeeded".equals(existing.status())) {
            throw error(
                    HttpStatus.CONFLICT,
                    CODE_FREE_USED,
                    "这次免费生成已经用完，请登录后继续生成。",
                    true,
                    true
            );
        }
        LocalDateTime expireBefore = now.minusSeconds(GuestWeeklyReportLimits.RESERVATION_TIMEOUT_SECONDS);
        int updated = jdbc.update(
                """
                UPDATE guest_weekly_report_quota
                SET reserved_at = ?, updated_at = ?
                WHERE visitor_id = ? AND status = 'reserved' AND reserved_at < ?
                """,
                Timestamp.valueOf(now),
                Timestamp.valueOf(now),
                visitorId,
                Timestamp.valueOf(expireBefore)
        );
        if (updated == 1) {
            return;
        }
        throw error(HttpStatus.CONFLICT, CODE_IN_PROGRESS, "正在生成周报，请稍后再试。这次未完成不会占用免费次数。", false, false);
    }

    private void markSucceeded(String visitorId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update(
                """
                UPDATE guest_weekly_report_quota
                SET status = 'succeeded', succeeded_at = ?, updated_at = ?
                WHERE visitor_id = ? AND status = 'reserved'
                """,
                Timestamp.valueOf(now),
                Timestamp.valueOf(now),
                visitorId
        );
    }

    private void releaseReservation(String visitorId) {
        jdbc.update(
                """
                DELETE FROM guest_weekly_report_quota
                WHERE visitor_id = ? AND status = 'reserved'
                """,
                visitorId
        );
    }

    private boolean hasSucceeded(String visitorId) {
        QuotaRow row = loadQuota(visitorId);
        return row != null && "succeeded".equals(row.status());
    }

    private QuotaRow loadQuota(String visitorId) {
        try {
            return jdbc.queryForObject(
                    """
                    SELECT status, reserved_at FROM guest_weekly_report_quota WHERE visitor_id = ?
                    """,
                    (rs, rowNum) -> new QuotaRow(rs.getString("status"), rs.getTimestamp("reserved_at")),
                    visitorId
            );
        } catch (EmptyResultDataAccessException ignored) {
            return null;
        }
    }

    private void record(String visitorId, String outcome, int inputLength, String errorCode, boolean pythonForwarded) {
        jdbc.update(
                """
                INSERT INTO guest_weekly_report_generation (
                  visitor_id, outcome, guest_free, input_length, error_code, python_forwarded, created_at
                ) VALUES (?, ?, 1, ?, ?, ?, ?)
                """,
                visitorId,
                outcome,
                inputLength,
                errorCode,
                pythonForwarded ? 1 : 0,
                Timestamp.valueOf(LocalDateTime.now())
        );
    }

    private GeneratedReport normalizeReport(Map<String, Object> python) {
        if (python == null || python.isEmpty()) {
            throw error(
                    HttpStatus.BAD_GATEWAY,
                    CODE_FAILED,
                    "周报生成失败，请稍后重试。这次失败不会占用免费次数。",
                    false,
                    false
            );
        }
        String progress = firstText(python, "progress", "thisWeekProgress", "本周进展");
        String blockers = firstText(python, "blockers", "blockingItems", "阻塞项");
        String nextPlan = firstText(python, "nextWeek", "nextPlan", "nextWeekPlan", "下周计划");
        Object sections = python.get("sections");
        if (sections instanceof Map<?, ?> sectionMap) {
            if (progress == null) {
                progress = text(sectionMap.get("progress"));
            }
            if (blockers == null) {
                blockers = text(sectionMap.get("blockers"));
            }
            if (nextPlan == null) {
                nextPlan = firstSectionText(sectionMap, "nextWeek", "nextPlan", "nextWeekPlan");
            }
        }
        String markdown = firstText(python, "markdown", "content", "report");
        if (markdown == null && progress != null && blockers != null && nextPlan != null) {
            markdown = assembleMarkdown(progress, blockers, nextPlan);
        }
        if (markdown != null) {
            if (progress == null) {
                progress = sectionFromMarkdown(markdown, GuestWeeklyReportLimits.SECTION_PROGRESS);
            }
            if (blockers == null) {
                blockers = sectionFromMarkdown(markdown, GuestWeeklyReportLimits.SECTION_BLOCKERS);
            }
            if (nextPlan == null) {
                nextPlan = sectionFromMarkdown(markdown, GuestWeeklyReportLimits.SECTION_NEXT_PLAN);
            }
        }
        if (isBlank(markdown) || isBlank(progress) || isBlank(blockers) || isBlank(nextPlan)
                || !markdown.contains(GuestWeeklyReportLimits.SECTION_PROGRESS)
                || !markdown.contains(GuestWeeklyReportLimits.SECTION_BLOCKERS)
                || !markdown.contains(GuestWeeklyReportLimits.SECTION_NEXT_PLAN)) {
            throw error(
                    HttpStatus.BAD_GATEWAY,
                    CODE_INCOMPLETE,
                    "生成结果缺少「本周进展」「阻塞项」或「下周计划」，请稍后重试。这次失败不会占用免费次数。",
                    false,
                    false
            );
        }
        String title = firstText(python, "title");
        String filename = firstText(python, "filename");
        return new GeneratedReport(
                title == null ? GuestWeeklyReportLimits.DEFAULT_TITLE : title,
                filename == null ? GuestWeeklyReportLimits.DEFAULT_FILENAME : filename,
                markdown,
                progress,
                blockers,
                nextPlan
        );
    }

    private Map<String, Object> successBody(String visitorId, GeneratedReport report) {
        Map<String, Object> sections = new LinkedHashMap<>();
        sections.put("progress", report.progress());
        sections.put("blockers", report.blockers());
        sections.put("nextPlan", report.nextPlan());
        sections.put("nextWeek", report.nextPlan());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("accepted", true);
        body.put("succeeded", true);
        body.put("guestFree", true);
        body.put("visitorId", visitorId);
        body.put("title", report.title());
        body.put("filename", report.filename());
        body.put("markdown", report.markdown());
        body.put("progress", report.progress());
        body.put("blockers", report.blockers());
        body.put("nextPlan", report.nextPlan());
        body.put("nextWeek", report.nextPlan());
        body.put("sections", sections);
        body.put("freeGenerationAvailable", false);
        body.put("remainingFreeGenerations", 0);
        body.put("used", true);
        body.put("loginRequired", true);
        body.put("loginRequiredForNextGeneration", true);
        body.put("loginPromptAfterDownload", true);
        body.put("maxNotesLength", GuestWeeklyReportLimits.MAX_NOTES_LENGTH);
        return body;
    }

    private String requireVisitorId(String visitorId) {
        try {
            return AnalyticsFieldSanitizer.visitorId(visitorId, true);
        } catch (ResponseStatusException exception) {
            String reason = exception.getReason() == null ? "" : exception.getReason();
            if (reason.contains("required")) {
                throw error(HttpStatus.BAD_REQUEST, CODE_VISITOR_ID_REQUIRED, "缺少访客标识，无法生成周报。", false, false);
            }
            throw error(HttpStatus.BAD_REQUEST, CODE_VISITOR_ID_INVALID, "访客标识无效，无法生成周报。", false, false);
        }
    }

    private String requireNotes(Object raw) {
        String notes = stringValue(raw);
        if (notes == null || notes.trim().isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, CODE_NOTES_REQUIRED, "请贴入一段纪要后再生成。", false, false);
        }
        String trimmed = notes.trim();
        if (trimmed.length() < GuestWeeklyReportLimits.MIN_NOTES_LENGTH) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    CODE_NOTES_TOO_SHORT,
                    "纪要至少 " + GuestWeeklyReportLimits.MIN_NOTES_LENGTH + " 字，请补充后再生成。",
                    false,
                    false
            );
        }
        if (trimmed.length() > GuestWeeklyReportLimits.MAX_NOTES_LENGTH) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    CODE_NOTES_TOO_LONG,
                    "纪要超过 " + GuestWeeklyReportLimits.MAX_NOTES_LENGTH + " 字，请缩短后再生成。",
                    false,
                    false
            );
        }
        return trimmed;
    }

    private static String assembleMarkdown(String progress, String blockers, String nextPlan) {
        return "# " + GuestWeeklyReportLimits.DEFAULT_TITLE + "\n\n"
                + "## " + GuestWeeklyReportLimits.SECTION_PROGRESS + "\n\n" + progress + "\n\n"
                + "## " + GuestWeeklyReportLimits.SECTION_BLOCKERS + "\n\n" + blockers + "\n\n"
                + "## " + GuestWeeklyReportLimits.SECTION_NEXT_PLAN + "\n\n" + nextPlan + "\n";
    }

    private static String sectionFromMarkdown(String markdown, String heading) {
        String marker = "## " + heading;
        int start = markdown.indexOf(marker);
        if (start < 0) {
            marker = heading;
            start = markdown.indexOf(marker);
            if (start < 0) {
                return null;
            }
        }
        int contentStart = start + marker.length();
        int next = markdown.indexOf("\n## ", contentStart);
        String section = next < 0 ? markdown.substring(contentStart) : markdown.substring(contentStart, next);
        String trimmed = section.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private boolean pythonQuotaUsed(String visitorId) {
        try {
            Map<String, Object> python = ai.getGuestWeeklyReportQuota(visitorId);
            if (python == null) {
                return false;
            }
            if (Boolean.TRUE.equals(python.get("loginRequired")) || Boolean.FALSE.equals(python.get("freeGenerationAvailable"))) {
                return true;
            }
            Object remaining = python.get("remainingFreeGenerations");
            return remaining instanceof Number number && number.intValue() <= 0;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private GuestWeeklyReportException mapUpstream(String visitorId, int inputLength, GuestWeeklyReportUpstreamException exception) {
        String pythonCode = exception.pythonCode();
        if (exception.status() == 409 && "login_required".equals(pythonCode)) {
            markSucceeded(visitorId);
            record(visitorId, "failed", inputLength, CODE_FREE_USED, true);
            log.info(
                    "guest weekly report generated outcome=failed guestFree=true visitorId={} inputLength={} errorCode={}",
                    visitorId,
                    inputLength,
                    CODE_FREE_USED
            );
            return error(
                    HttpStatus.CONFLICT,
                    CODE_FREE_USED,
                    "这次免费生成已经用完，请登录后继续生成。",
                    true,
                    true
            );
        }
        releaseReservation(visitorId);
        String mapped = exception.status() == 409 && "generation_in_progress".equals(pythonCode)
                ? CODE_IN_PROGRESS
                : CODE_FAILED;
        record(visitorId, "failed", inputLength, mapped, true);
        log.info(
                "guest weekly report generated outcome=failed guestFree=true visitorId={} inputLength={} errorCode={}",
                visitorId,
                inputLength,
                mapped
        );
        if (CODE_IN_PROGRESS.equals(mapped)) {
            return error(
                    HttpStatus.CONFLICT,
                    CODE_IN_PROGRESS,
                    "正在生成周报，请稍后再试。这次未完成不会占用免费次数。",
                    false,
                    false
            );
        }
        return error(
                HttpStatus.BAD_GATEWAY,
                CODE_FAILED,
                "周报生成失败，请稍后重试。这次失败不会占用免费次数。",
                false,
                false
        );
    }

    private static String firstSectionText(Map<?, ?> sections, String... keys) {
        for (String key : keys) {
            String value = text(sections.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String firstText(Map<String, Object> source, String... keys) {
        for (String key : keys) {
            String value = text(source.get(key));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static String text(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.util.Collection<?> collection) {
            String joined = collection.stream()
                    .map(GuestWeeklyReportService::text)
                    .filter(item -> item != null && !item.isBlank())
                    .map(item -> item.startsWith("-") ? item : "- " + item)
                    .collect(java.util.stream.Collectors.joining("\n"));
            return joined.isBlank() ? null : joined;
        }
        String trimmed = String.valueOf(value).trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static GuestWeeklyReportException error(
            HttpStatus status,
            String code,
            String message,
            boolean loginRequired,
            boolean quotaConsumed
    ) {
        return new GuestWeeklyReportException(status, code, message, loginRequired, quotaConsumed);
    }

    private record QuotaRow(String status, Timestamp reservedAt) {
    }

    private record GeneratedReport(
            String title,
            String filename,
            String markdown,
            String progress,
            String blockers,
            String nextPlan
    ) {
    }
}
