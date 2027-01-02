package com.example.aiapp.service;

import com.example.aiapp.domain.dto.AcquisitionSourceDTO;
import com.example.aiapp.experience.AnalyticsFieldSanitizer;
import com.example.aiapp.infrastructure.client.AiServiceClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 首次触达来源：访客与用户各记一条，后到的来源不覆盖最早记录。
 * 写入 Java 后转发到 Python 已有的 acquisition 接口，并在登录后把访客关联到用户。
 */
@Service
public class AcquisitionSourceService {

    public static final String SUBJECT_USER = "user";
    public static final String SUBJECT_VISITOR = "visitor";

    private static final Logger log = LoggerFactory.getLogger(AcquisitionSourceService.class);

    private final JdbcTemplate jdbc;
    private final AiServiceClient ai;

    public AcquisitionSourceService(JdbcTemplate jdbc, AiServiceClient ai) {
        this.jdbc = jdbc;
        this.ai = ai;
    }

    @Transactional
    public void recordVisitorFirstTouch(AcquisitionSourceDTO source) {
        if (source == null) {
            return;
        }
        String visitorId = AnalyticsFieldSanitizer.visitorId(source.visitorId(), false);
        if (visitorId == null) {
            return;
        }
        insertIfAbsent(SUBJECT_VISITOR, visitorId, visitorId, source);
        forwardGuestAcquisition(visitorId, source);
    }

    @Transactional
    public void recordUserFirstTouch(long userId, AcquisitionSourceDTO source) {
        AcquisitionSourceDTO safe = source == null ? AcquisitionSourceDTO.empty() : source;
        String visitorId = AnalyticsFieldSanitizer.visitorId(safe.visitorId(), false);
        if (visitorId != null && hasCampaign(safe)) {
            insertIfAbsent(SUBJECT_VISITOR, visitorId, visitorId, safe);
            forwardGuestAcquisition(visitorId, safe);
        }
        if (visitorId == null && !safe.hasAnyValue()) {
            return;
        }
        AcquisitionSourceDTO resolved = resolveUserSource(safe, visitorId);
        insertIfAbsent(SUBJECT_USER, String.valueOf(userId), visitorId, resolved);
        forwardUserAcquisition(userId, visitorId, resolved);
    }

    public Map<String, Object> summarize(int days) {
        List<Map<String, Object>> bySource = jdbc.query(
                """
                SELECT COALESCE(utm_source, '(direct)') AS utm_source, COUNT(*) AS total
                FROM experience_acquisition_source
                WHERE subject_type = 'user'
                  AND first_seen_at >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                GROUP BY COALESCE(utm_source, '(direct)')
                ORDER BY total DESC, utm_source ASC
                """,
                (rs, rowNum) -> Map.of(
                        "utmSource", rs.getString("utm_source"),
                        "users", rs.getLong("total")
                ),
                days
        );
        Long users = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM experience_acquisition_source
                WHERE subject_type = 'user'
                  AND first_seen_at >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                """,
                Long.class,
                days
        );
        Long visitors = jdbc.queryForObject(
                """
                SELECT COUNT(*) FROM experience_acquisition_source
                WHERE subject_type = 'visitor'
                  AND first_seen_at >= DATE_SUB(NOW(6), INTERVAL ? DAY)
                """,
                Long.class,
                days
        );
        return Map.of(
                "usersWithSource", users == null ? 0L : users,
                "visitorsWithSource", visitors == null ? 0L : visitors,
                "byUtmSource", bySource
        );
    }

    private AcquisitionSourceDTO resolveUserSource(AcquisitionSourceDTO source, String visitorId) {
        if (hasCampaign(source) || visitorId == null) {
            return source;
        }
        List<AcquisitionSourceDTO> existing = jdbc.query(
                """
                SELECT visitor_id, utm_source, utm_medium, utm_campaign, utm_content, utm_term, referrer
                FROM experience_acquisition_source
                WHERE subject_type = 'visitor' AND subject_id = ?
                LIMIT 1
                """,
                (rs, rowNum) -> new AcquisitionSourceDTO(
                        rs.getString("visitor_id"),
                        rs.getString("utm_source"),
                        rs.getString("utm_medium"),
                        rs.getString("utm_campaign"),
                        rs.getString("utm_content"),
                        rs.getString("utm_term"),
                        rs.getString("referrer")
                ),
                visitorId
        );
        return existing.isEmpty() ? source : existing.get(0);
    }

    private void insertIfAbsent(String subjectType, String subjectId, String visitorId, AcquisitionSourceDTO source) {
        jdbc.update(
                """
                INSERT INTO experience_acquisition_source (
                  subject_type, subject_id, visitor_id,
                  utm_source, utm_medium, utm_campaign, utm_content, utm_term, referrer, first_seen_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE subject_id = subject_id
                """,
                subjectType,
                subjectId,
                visitorId,
                AnalyticsFieldSanitizer.utm(source.utmSource()),
                AnalyticsFieldSanitizer.utm(source.utmMedium()),
                AnalyticsFieldSanitizer.utm(source.utmCampaign()),
                AnalyticsFieldSanitizer.utm(source.utmContent()),
                AnalyticsFieldSanitizer.utm(source.utmTerm()),
                AnalyticsFieldSanitizer.referrer(source.referrer()),
                Timestamp.valueOf(LocalDateTime.now())
        );
    }

    private void forwardGuestAcquisition(String visitorId, AcquisitionSourceDTO source) {
        try {
            ai.postJson("/ai/experience/guest-acquisition/{visitorId}", pythonAcquisitionPayload(source, visitorId), visitorId);
        } catch (RuntimeException exception) {
            log.warn("Python guest acquisition store did not accept visitor first touch");
        }
    }

    private void forwardUserAcquisition(long userId, String visitorId, AcquisitionSourceDTO source) {
        try {
            ai.postJson(
                    "/ai/experience/acquisition/{userId}",
                    pythonAcquisitionPayload(source, visitorId),
                    String.valueOf(userId)
            );
        } catch (RuntimeException exception) {
            log.warn("Python user acquisition store did not accept first touch");
        }
    }

    private Map<String, Object> pythonAcquisitionPayload(AcquisitionSourceDTO source, String visitorId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("utmSource", clipForPython(source.utmSource()));
        payload.put("utmMedium", clipForPython(source.utmMedium()));
        payload.put("utmCampaign", clipForPython(source.utmCampaign()));
        payload.put("utmContent", clipForPython(source.utmContent()));
        payload.put("utmTerm", clipForPython(source.utmTerm()));
        payload.put("referrer", source.referrer());
        payload.put("visitorId", visitorId);
        return payload;
    }

    private static String clipForPython(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 128 ? value : value.substring(0, 128);
    }

    private static boolean hasCampaign(AcquisitionSourceDTO source) {
        return notBlank(source.utmSource())
                || notBlank(source.utmMedium())
                || notBlank(source.utmCampaign())
                || notBlank(source.utmContent())
                || notBlank(source.utmTerm())
                || notBlank(source.referrer());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
