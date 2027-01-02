package com.example.aiapp.service;

import com.example.aiapp.config.ExperienceAnalyticsProperties;
import com.example.aiapp.domain.dto.AcquisitionSourceDTO;
import com.example.aiapp.experience.AnalyticsFieldSanitizer;
import com.example.aiapp.experience.DownloadEventTypes;
import com.example.aiapp.infrastructure.client.AiServiceClient;
import com.example.aiapp.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 文档下载与保存统计。Java 落库以便按用户判断最早一次成功，并转发字段到 Python。
 */
@Service
public class DownloadAnalyticsService {

    private static final Logger log = LoggerFactory.getLogger(DownloadAnalyticsService.class);

    private final JdbcTemplate jdbc;
    private final AiServiceClient ai;
    private final AcquisitionSourceService acquisition;
    private final ExperienceAnalyticsProperties properties;

    public DownloadAnalyticsService(
            JdbcTemplate jdbc,
            AiServiceClient ai,
            AcquisitionSourceService acquisition,
            ExperienceAnalyticsProperties properties
    ) {
        this.jdbc = jdbc;
        this.ai = ai;
        this.acquisition = acquisition;
        this.properties = properties;
    }

    @Transactional
    public Map<String, Object> recordAuthenticated(CurrentUser user, Map<String, Object> request) {
        NormalizedEvent event = normalize(request, false);
        boolean excluded = isInternalAccount(user);
        acquisition.recordUserFirstTouch(user.id(), event.source());
        boolean firstSuccess = persist(user.id(), event, excluded);
        boolean pythonForwarded = forward(String.valueOf(user.id()), event, user.id(), excluded);
        markForwarded(user.id(), event, pythonForwarded);
        return response(event, firstSuccess, excluded, pythonForwarded);
    }

    @Transactional
    public Map<String, Object> recordPublic(Map<String, Object> request) {
        NormalizedEvent event = normalize(request, true);
        acquisition.recordVisitorFirstTouch(event.source());
        boolean firstSuccess = persist(null, event, false);
        String pythonUserId = "guest:" + event.visitorId();
        boolean pythonForwarded = forward(pythonUserId, event, null, false);
        markForwarded(null, event, pythonForwarded);
        return response(event, firstSuccess, false, pythonForwarded);
    }

    public Map<String, Object> summarize(int days) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String type : DownloadEventTypes.ALL) {
            counts.put(type, 0L);
        }
        jdbc.query(
                """
                SELECT event_type, COUNT(*) AS total
                FROM experience_download_event
                WHERE excluded_from_stats = 0
                  AND created_at >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                GROUP BY event_type
                """,
                rs -> {
                    counts.put(rs.getString("event_type"), rs.getLong("total"));
                },
                days
        );
        Long firstSuccessUsers = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM (
                  SELECT user_id
                  FROM experience_download_event
                  WHERE user_id IS NOT NULL
                    AND excluded_from_stats = 0
                    AND event_type = 'document_save_succeeded'
                    AND outcome = 'succeeded'
                  GROUP BY user_id
                  HAVING MIN(created_at) >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                ) first_success
                """,
                Long.class,
                days
        );
        Long firstSuccessVisitors = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM (
                  SELECT visitor_id
                  FROM experience_download_event
                  WHERE user_id IS NULL
                    AND visitor_id IS NOT NULL
                    AND excluded_from_stats = 0
                    AND event_type = 'guest_sample_report_download_started'
                  GROUP BY visitor_id
                  HAVING MIN(created_at) >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                ) first_guest
                """,
                Long.class,
                days
        );
        Long excluded = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM experience_download_event
                WHERE excluded_from_stats = 1
                  AND created_at >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                """,
                Long.class,
                days
        );
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("downloadStarted", counts.getOrDefault(DownloadEventTypes.DOCUMENT_DOWNLOAD_STARTED, 0L));
        summary.put("saveSucceeded", counts.getOrDefault(DownloadEventTypes.DOCUMENT_SAVE_SUCCEEDED, 0L));
        summary.put("saveCancelled", counts.getOrDefault(DownloadEventTypes.DOCUMENT_SAVE_CANCELLED, 0L));
        summary.put("saveFailed", counts.getOrDefault(DownloadEventTypes.DOCUMENT_SAVE_FAILED, 0L));
        summary.put("guestSampleDownloadStarted", counts.getOrDefault(DownloadEventTypes.GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED, 0L));
        summary.put("firstSuccessUsers", firstSuccessUsers == null ? 0L : firstSuccessUsers);
        summary.put("firstSuccessVisitors", firstSuccessVisitors == null ? 0L : firstSuccessVisitors);
        summary.put("excludedInternalEvents", excluded == null ? 0L : excluded);
        return summary;
    }

    boolean isInternalAccount(CurrentUser user) {
        if (user == null) {
            return false;
        }
        if (user.role() != null && "ADMIN".equalsIgnoreCase(user.role())) {
            return true;
        }
        if (user.username() != null && excludedUsernames().contains(user.username().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return user.id() != null && excludedUserIds().contains(String.valueOf(user.id()));
    }

    private boolean persist(Long userId, NormalizedEvent event, boolean excluded) {
        jdbc.update(
                """
                INSERT INTO experience_download_event (
                  user_id, visitor_id, event_type, outcome, page,
                  utm_source, utm_medium, utm_campaign, utm_content, utm_term, referrer,
                  excluded_from_stats, python_forwarded, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)
                """,
                userId,
                event.visitorId(),
                event.eventType(),
                event.outcome(),
                event.page(),
                event.source().utmSource(),
                event.source().utmMedium(),
                event.source().utmCampaign(),
                event.source().utmContent(),
                event.source().utmTerm(),
                event.source().referrer(),
                excluded ? 1 : 0,
                Timestamp.valueOf(LocalDateTime.now())
        );
        if (excluded || !DownloadEventTypes.isSuccess(event.eventType(), event.outcome())) {
            return false;
        }
        if (userId != null) {
            Integer count = jdbc.queryForObject(
                    """
                    SELECT COUNT(*) FROM experience_download_event
                    WHERE user_id = ? AND event_type = ? AND outcome = ? AND excluded_from_stats = 0
                    """,
                    Integer.class,
                    userId,
                    event.eventType(),
                    event.outcome()
            );
            return count != null && count == 1;
        }
        Integer count = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM experience_download_event
                WHERE user_id IS NULL AND visitor_id = ? AND event_type = ? AND excluded_from_stats = 0
                """,
                Integer.class,
                event.visitorId(),
                event.eventType()
        );
        return count != null && count == 1;
    }

    private boolean forward(String pythonUserId, NormalizedEvent event, Long userId, boolean excluded) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", event.eventType());
        payload.put("visitorId", event.visitorId());
        payload.put("outcome", event.outcome());
        payload.put("page", event.page());
        payload.put("utmSource", event.source().utmSource());
        payload.put("utmMedium", event.source().utmMedium());
        payload.put("utmCampaign", event.source().utmCampaign());
        payload.put("utmContent", event.source().utmContent());
        payload.put("utmTerm", event.source().utmTerm());
        payload.put("referrer", event.source().referrer());
        payload.put("excludedFromStats", excluded);
        if (userId != null) {
            payload.put("userId", String.valueOf(userId));
        }
        try {
            ai.postJson("/ai/experience/events/{userId}", payload, pythonUserId);
            return true;
        } catch (RuntimeException exception) {
            log.warn("Python product-event store did not accept download event {}", event.eventType());
            return false;
        }
    }

    private void markForwarded(Long userId, NormalizedEvent event, boolean pythonForwarded) {
        if (!pythonForwarded) {
            return;
        }
        if (userId != null) {
            jdbc.update(
                    """
                    UPDATE experience_download_event
                    SET python_forwarded = 1
                    WHERE id = (
                      SELECT id FROM (
                        SELECT id FROM experience_download_event
                        WHERE user_id = ? AND event_type = ?
                        ORDER BY id DESC LIMIT 1
                      ) latest
                    )
                    """,
                    userId,
                    event.eventType()
            );
            return;
        }
        jdbc.update(
                """
                UPDATE experience_download_event
                SET python_forwarded = 1
                WHERE id = (
                  SELECT id FROM (
                    SELECT id FROM experience_download_event
                    WHERE user_id IS NULL AND visitor_id = ? AND event_type = ?
                    ORDER BY id DESC LIMIT 1
                  ) latest
                )
                """,
                event.visitorId(),
                event.eventType()
        );
    }

    private NormalizedEvent normalize(Map<String, Object> request, boolean visitorRequired) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "event is required");
        }
        String eventType = stringValue(request.get("eventType"));
        if (!DownloadEventTypes.isDownloadEvent(eventType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unsupported download event");
        }
        String expected = DownloadEventTypes.expectedOutcome(eventType);
        String outcome = AnalyticsFieldSanitizer.outcome(stringValue(request.get("outcome")));
        if (outcome == null) {
            outcome = expected;
        }
        if (!expected.equals(outcome)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "outcome does not match eventType");
        }
        String visitorId = AnalyticsFieldSanitizer.visitorId(stringValue(request.get("visitorId")), visitorRequired);
        AcquisitionSourceDTO source = new AcquisitionSourceDTO(
                visitorId,
                AnalyticsFieldSanitizer.utm(stringValue(request.get("utmSource"))),
                AnalyticsFieldSanitizer.utm(stringValue(request.get("utmMedium"))),
                AnalyticsFieldSanitizer.utm(stringValue(request.get("utmCampaign"))),
                AnalyticsFieldSanitizer.utm(stringValue(request.get("utmContent"))),
                AnalyticsFieldSanitizer.utm(stringValue(request.get("utmTerm"))),
                AnalyticsFieldSanitizer.referrer(stringValue(request.get("referrer")))
        );
        return new NormalizedEvent(
                eventType,
                outcome,
                visitorId,
                AnalyticsFieldSanitizer.page(stringValue(request.get("page"))),
                source
        );
    }

    private Map<String, Object> response(
            NormalizedEvent event,
            boolean firstSuccess,
            boolean excluded,
            boolean pythonForwarded
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("accepted", true);
        body.put("stored", true);
        body.put("eventType", event.eventType());
        body.put("outcome", event.outcome());
        body.put("firstSuccess", firstSuccess);
        body.put("excludedFromStats", excluded);
        body.put("pythonForwarded", pythonForwarded);
        return body;
    }

    private Set<String> excludedUsernames() {
        return split(properties.excludedUsernames()).stream()
                .map(value -> value.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }

    private Set<String> excludedUserIds() {
        return Set.copyOf(split(properties.excludedUserIds()));
    }

    private static java.util.List<String> split(String raw) {
        if (raw == null || raw.isBlank()) {
            return java.util.List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private record NormalizedEvent(
            String eventType,
            String outcome,
            String visitorId,
            String page,
            AcquisitionSourceDTO source
    ) {
    }
}
