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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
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
        FirstMarks marks = persist(user.id(), event, excluded);
        boolean pythonForwarded = forwardAuthenticated(String.valueOf(user.id()), event, excluded);
        markForwarded(user.id(), event, pythonForwarded);
        return response(event, marks, excluded, pythonForwarded);
    }

    @Transactional
    public Map<String, Object> recordPublic(Map<String, Object> request) {
        NormalizedEvent event = normalize(request, true);
        acquisition.recordVisitorFirstTouch(event.source());
        FirstMarks marks = persist(null, event, false);
        boolean pythonForwarded = forwardGuest(event);
        markForwarded(null, event, pythonForwarded);
        return response(event, marks, false, pythonForwarded);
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
        Long firstDownloadStartedUsers = countFirstUsers(days, DownloadEventTypes.DOCUMENT_DOWNLOAD_STARTED);
        Long firstSaveSucceededUsers = countFirstUsers(days, DownloadEventTypes.DOCUMENT_SAVE_SUCCEEDED);
        Long firstGuestSampleVisitors = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM (
                  SELECT visitor_id
                  FROM experience_download_event
                  WHERE user_id IS NULL
                    AND visitor_id IS NOT NULL
                    AND excluded_from_stats = 0
                    AND event_type = 'guest_sample_report_download_started'
                    AND outcome IN ('downloaded', 'started')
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
        summary.put("firstDownloadStartedUsers", firstDownloadStartedUsers == null ? 0L : firstDownloadStartedUsers);
        summary.put("firstSaveSucceededUsers", firstSaveSucceededUsers == null ? 0L : firstSaveSucceededUsers);
        summary.put("firstGuestSampleDownloadVisitors", firstGuestSampleVisitors == null ? 0L : firstGuestSampleVisitors);
        summary.put("excludedInternalEvents", excluded == null ? 0L : excluded);
        summary.put(
                "firstSuccessDefinition",
                "发起下载与确认保存分开统计：firstDownloadStartedUsers 只看 document_download_started，firstSaveSucceededUsers 只看 document_save_succeeded。"
        );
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

    private Long countFirstUsers(int days, String eventType) {
        return jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM (
                  SELECT user_id
                  FROM experience_download_event
                  WHERE user_id IS NOT NULL
                    AND excluded_from_stats = 0
                    AND event_type = ?
                  GROUP BY user_id
                  HAVING MIN(created_at) >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                ) first_success
                """,
                Long.class,
                eventType,
                days
        );
    }

    private FirstMarks persist(Long userId, NormalizedEvent event, boolean excluded) {
        jdbc.update(
                """
                INSERT INTO experience_download_event (
                  user_id, visitor_id, event_type, outcome, page,
                  utm_source, utm_medium, utm_campaign, utm_content, utm_term, referrer,
                  occurred_at, excluded_from_stats, python_forwarded, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)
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
                event.occurredAt() == null ? null : Timestamp.from(event.occurredAt()),
                excluded ? 1 : 0,
                Timestamp.valueOf(LocalDateTime.now())
        );
        if (excluded) {
            return FirstMarks.none();
        }
        String firstDownloadAt = earliest(userId, event.visitorId(), DownloadEventTypes.DOCUMENT_DOWNLOAD_STARTED);
        String firstSaveAt = earliest(userId, event.visitorId(), DownloadEventTypes.DOCUMENT_SAVE_SUCCEEDED);
        boolean firstDownload = DownloadEventTypes.isDownloadStartedSuccess(event.eventType(), event.outcome())
                && countEvents(userId, event.visitorId(), DownloadEventTypes.DOCUMENT_DOWNLOAD_STARTED) == 1;
        boolean firstSave = DownloadEventTypes.isSaveSucceeded(event.eventType(), event.outcome())
                && countEvents(userId, event.visitorId(), DownloadEventTypes.DOCUMENT_SAVE_SUCCEEDED) == 1;
        return new FirstMarks(firstDownload, firstSave, firstDownloadAt, firstSaveAt);
    }

    private int countEvents(Long userId, String visitorId, String eventType) {
        Integer count;
        if (userId != null) {
            count = jdbc.queryForObject(
                    """
                    SELECT COUNT(*) FROM experience_download_event
                    WHERE user_id = ? AND event_type = ? AND excluded_from_stats = 0
                    """,
                    Integer.class,
                    userId,
                    eventType
            );
        } else {
            count = jdbc.queryForObject(
                    """
                    SELECT COUNT(*) FROM experience_download_event
                    WHERE user_id IS NULL AND visitor_id = ? AND event_type = ? AND excluded_from_stats = 0
                    """,
                    Integer.class,
                    visitorId,
                    eventType
            );
        }
        return count == null ? 0 : count;
    }

    private String earliest(Long userId, String visitorId, String eventType) {
        Timestamp timestamp;
        if (userId != null) {
            timestamp = jdbc.queryForObject(
                    """
                    SELECT MIN(COALESCE(occurred_at, created_at)) FROM experience_download_event
                    WHERE user_id = ? AND event_type = ? AND excluded_from_stats = 0
                    """,
                    Timestamp.class,
                    userId,
                    eventType
            );
        } else {
            timestamp = jdbc.queryForObject(
                    """
                    SELECT MIN(COALESCE(occurred_at, created_at)) FROM experience_download_event
                    WHERE user_id IS NULL AND visitor_id = ? AND event_type = ? AND excluded_from_stats = 0
                    """,
                    Timestamp.class,
                    visitorId,
                    eventType
            );
        }
        return timestamp == null ? null : timestamp.toLocalDateTime().toString();
    }

    private boolean forwardAuthenticated(String userId, NormalizedEvent event, boolean excluded) {
        return postPython("/ai/experience/events/{userId}", pythonPayload(event, excluded), userId);
    }

    private boolean forwardGuest(NormalizedEvent event) {
        return postPython("/ai/experience/guest-events/{visitorId}", pythonPayload(event, false), event.visitorId());
    }

    private Map<String, Object> pythonPayload(NormalizedEvent event, boolean internalAccount) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventType", event.eventType());
        payload.put("visitorId", event.visitorId());
        payload.put("outcome", event.outcome());
        payload.put("status", DownloadEventTypes.pythonStatus(event.eventType(), event.outcome()));
        payload.put("actionType", DownloadEventTypes.pythonActionType(event.eventType()));
        payload.put("page", DownloadEventTypes.pythonPage(event.eventType(), event.page()));
        payload.put("utmSource", clipForPython(event.source().utmSource()));
        payload.put("utmMedium", clipForPython(event.source().utmMedium()));
        payload.put("utmCampaign", clipForPython(event.source().utmCampaign()));
        payload.put("utmContent", clipForPython(event.source().utmContent()));
        payload.put("utmTerm", clipForPython(event.source().utmTerm()));
        payload.put("referrer", event.source().referrer());
        payload.put("internalAccount", internalAccount);
        if (event.occurredAt() != null) {
            payload.put("occurredAt", event.occurredAt().toString());
        }
        return payload;
    }

    private boolean postPython(String path, Map<String, Object> payload, String actorId) {
        try {
            Map<String, Object> response = ai.postJson(path, payload, actorId);
            return response != null && !Boolean.FALSE.equals(response.get("accepted"));
        } catch (RuntimeException exception) {
            log.warn("Python product-event store did not accept download event {}", payload.get("eventType"));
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
        String outcome = AnalyticsFieldSanitizer.outcome(stringValue(request.get("outcome")));
        if (outcome == null) {
            outcome = DownloadEventTypes.defaultOutcome(eventType);
        }
        if (!DownloadEventTypes.isAllowedOutcome(eventType, outcome)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "outcome does not match eventType");
        }
        outcome = DownloadEventTypes.canonicalOutcome(eventType, outcome);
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
                source,
                parseOccurredAt(stringValue(request.get("occurredAt")))
        );
    }

    private Instant parseOccurredAt(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        Instant parsed = null;
        try {
            parsed = Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                parsed = OffsetDateTime.parse(value).toInstant();
            } catch (DateTimeParseException ignoredAgain) {
                try {
                    parsed = LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
                } catch (DateTimeParseException ignoredLocal) {
                    return null;
                }
            }
        }
        Instant now = Instant.now();
        if (parsed.isAfter(now.plus(Duration.ofDays(1))) || parsed.isBefore(now.minus(Duration.ofDays(365)))) {
            return null;
        }
        return parsed;
    }

    private Map<String, Object> response(
            NormalizedEvent event,
            FirstMarks marks,
            boolean excluded,
            boolean pythonForwarded
    ) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("accepted", true);
        body.put("stored", true);
        body.put("eventType", event.eventType());
        body.put("outcome", event.outcome());
        body.put("firstDownloadStarted", marks.firstDownloadStarted());
        body.put("firstSaveSucceeded", marks.firstSaveSucceeded());
        body.put("firstDownloadStartedAt", marks.firstDownloadStartedAt());
        body.put("firstSaveSucceededAt", marks.firstSaveSucceededAt());
        body.put("excludedFromStats", excluded);
        body.put("pythonForwarded", pythonForwarded);
        if (event.occurredAt() != null) {
            body.put("occurredAt", event.occurredAt().toString());
        }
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

    private static String clipForPython(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 128 ? value : value.substring(0, 128);
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private record NormalizedEvent(
            String eventType,
            String outcome,
            String visitorId,
            String page,
            AcquisitionSourceDTO source,
            Instant occurredAt
    ) {
    }

    private record FirstMarks(
            boolean firstDownloadStarted,
            boolean firstSaveSucceeded,
            String firstDownloadStartedAt,
            String firstSaveSucceededAt
    ) {
        static FirstMarks none() {
            return new FirstMarks(false, false, null, null);
        }
    }
}
