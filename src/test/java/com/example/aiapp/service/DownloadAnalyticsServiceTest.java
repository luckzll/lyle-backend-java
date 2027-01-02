package com.example.aiapp.service;

import com.example.aiapp.config.ExperienceAnalyticsProperties;
import com.example.aiapp.infrastructure.client.AiServiceClient;
import com.example.aiapp.security.CurrentUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DownloadAnalyticsServiceTest {

    private static final String VISITOR_UUID = "550e8400-e29b-41d4-a716-446655440000";

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AiServiceClient ai = mock(AiServiceClient.class);
    private final AcquisitionSourceService acquisition = mock(AcquisitionSourceService.class);
    private DownloadAnalyticsService service;

    @BeforeEach
    void setUp() {
        service = new DownloadAnalyticsService(
                jdbc,
                ai,
                acquisition,
                new ExperienceAnalyticsProperties("qa-tester,internal-demo", "9001")
        );
        when(ai.postJson(anyString(), any(), any())).thenReturn(Map.of("accepted", true));
        when(jdbc.queryForObject(contains("COUNT(*) FROM experience_download_event"), eq(Integer.class), any(), any()))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("MIN(COALESCE(occurred_at, created_at))"), eq(Timestamp.class), any(), any()))
                .thenReturn(Timestamp.valueOf("2027-01-02 10:00:00"));
    }

    @Test
    void frontendSaveOutcomeSavedIsStoredAndForwardedWithPythonFields() {
        CurrentUser user = new CurrentUser(42L, "writer", "USER");
        Map<String, Object> result = service.recordAuthenticated(user, Map.of(
                "eventType", "document_save_succeeded",
                "outcome", "saved",
                "page", "chat",
                "visitorId", VISITOR_UUID,
                "utmSource", "xiaohongshu",
                "utmMedium", "social",
                "utmCampaign", "weekly-report",
                "referrer", "https://www.xiaohongshu.com/explore"
        ));

        assertThat(result)
                .containsEntry("accepted", true)
                .containsEntry("outcome", "saved")
                .containsEntry("firstSaveSucceeded", true)
                .containsEntry("firstDownloadStarted", false)
                .containsEntry("excludedFromStats", false)
                .containsEntry("pythonForwarded", true);
        assertThat(result.get("firstSaveSucceededAt")).isEqualTo("2027-01-02T10:00");
        assertThat(result).doesNotContainKey("firstSuccess");

        verify(jdbc).update(contains("INSERT INTO experience_download_event"),
                eq(42L), eq(VISITOR_UUID), eq("document_save_succeeded"), eq("saved"), eq("chat"),
                eq("xiaohongshu"), eq("social"), eq("weekly-report"), eq(null), eq(null),
                eq("https://www.xiaohongshu.com/explore"), eq(null), eq(0), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), payload.capture(), eq("42"));
        assertThat(payload.getValue())
                .containsEntry("eventType", "document_save_succeeded")
                .containsEntry("status", "saved")
                .containsEntry("actionType", "save")
                .containsEntry("page", "chat")
                .containsEntry("internalAccount", false)
                .containsEntry("utmSource", "xiaohongshu");
        verify(acquisition).recordUserFirstTouch(eq(42L), any());
    }

    @Test
    void frontendDownloadOutcomeDownloadedIsAcceptedAndKeptSeparateFromSave() {
        CurrentUser user = new CurrentUser(42L, "writer", "USER");
        Map<String, Object> result = service.recordAuthenticated(user, Map.of(
                "eventType", "document_download_started",
                "outcome", "downloaded",
                "page", "chat"
        ));

        assertThat(result)
                .containsEntry("outcome", "downloaded")
                .containsEntry("firstDownloadStarted", true)
                .containsEntry("firstSaveSucceeded", false);
        assertThat(result.get("firstDownloadStartedAt")).isEqualTo("2027-01-02T10:00");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), payload.capture(), eq("42"));
        assertThat(payload.getValue())
                .containsEntry("status", "downloaded")
                .containsEntry("actionType", "download")
                .containsEntry("page", "chat");
    }

    @Test
    void cancelAndFailureStayDistinctFromStartedDownload() {
        CurrentUser user = new CurrentUser(42L, "writer", "USER");
        service.recordAuthenticated(user, Map.of("eventType", "document_download_started", "outcome", "downloaded"));
        service.recordAuthenticated(user, Map.of("eventType", "document_save_cancelled", "outcome", "cancelled"));
        service.recordAuthenticated(user, Map.of("eventType", "document_save_failed", "outcome", "failed"));

        verify(ai).postJson(eq("/ai/experience/events/{userId}"), org.mockito.ArgumentMatchers.argThat(payload ->
                "downloaded".equals(payload.get("status")) && "download".equals(payload.get("actionType"))), eq("42"));
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), org.mockito.ArgumentMatchers.argThat(payload ->
                "cancelled".equals(payload.get("status")) && "cancel".equals(payload.get("actionType"))), eq("42"));
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), org.mockito.ArgumentMatchers.argThat(payload ->
                "failed".equals(payload.get("status")) && "save".equals(payload.get("actionType"))), eq("42"));
    }

    @Test
    void mismatchedOutcomeIsRejected() {
        CurrentUser user = new CurrentUser(42L, "writer", "USER");
        assertThatThrownBy(() -> service.recordAuthenticated(user, Map.of(
                "eventType", "document_save_succeeded",
                "outcome", "cancelled"
        ))).isInstanceOf(ResponseStatusException.class);
        verify(jdbc, never()).update(anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void publicGuestEventsUseRawVisitorIdAndGuestEventsPath() {
        assertThatThrownBy(() -> service.recordPublic(Map.of(
                "eventType", "guest_sample_report_download_started"
        ))).isInstanceOf(ResponseStatusException.class);

        Map<String, Object> result = service.recordPublic(Map.of(
                "eventType", "guest_sample_report_download_started",
                "outcome", "downloaded",
                "page", "chat",
                "visitorId", VISITOR_UUID,
                "utmSource", "xiaohongshu"
        ));

        assertThat(result)
                .containsEntry("stored", true)
                .containsEntry("outcome", "downloaded")
                .containsEntry("pythonForwarded", true);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/guest-events/{visitorId}"), payload.capture(), eq(VISITOR_UUID));
        verify(ai, never()).postJson(eq("/ai/experience/events/{userId}"), any(), eq("guest:" + VISITOR_UUID));
        verify(ai, never()).postJson(anyString(), any(), eq("anonymous-auth"));
        assertThat(payload.getValue())
                .containsEntry("status", "downloaded")
                .containsEntry("actionType", "sample_report")
                .containsEntry("page", "guest")
                .containsEntry("internalAccount", false);
    }

    @Test
    void guestSampleFailureIsForwardedAsFailedRatherThanDownloaded() {
        Map<String, Object> result = service.recordPublic(Map.of(
                "eventType", "guest_sample_report_download_started",
                "outcome", "failed",
                "page", "chat",
                "visitorId", VISITOR_UUID
        ));

        assertThat(result)
                .containsEntry("stored", true)
                .containsEntry("outcome", "failed")
                .containsEntry("pythonForwarded", true);
        verify(jdbc).update(contains("INSERT INTO experience_download_event"),
                eq(null), eq(VISITOR_UUID), eq("guest_sample_report_download_started"), eq("failed"), eq("chat"),
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), eq(0), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/guest-events/{visitorId}"), payload.capture(), eq(VISITOR_UUID));
        assertThat(payload.getValue())
                .containsEntry("outcome", "failed")
                .containsEntry("status", "failed")
                .containsEntry("actionType", "sample_report")
                .containsEntry("page", "guest");
        assertThat(payload.getValue().get("status")).isNotEqualTo("downloaded");
    }

    @Test
    void frontendOccurredAtIsStoredAndForwarded() {
        Map<String, Object> result = service.recordPublic(Map.of(
                "eventType", "guest_sample_report_download_started",
                "outcome", "downloaded",
                "page", "chat",
                "visitorId", VISITOR_UUID,
                "occurredAt", "2027-01-02T10:32:37.123Z"
        ));

        assertThat(result).containsEntry("occurredAt", "2027-01-02T10:32:37.123Z");
        verify(jdbc).update(contains("INSERT INTO experience_download_event"),
                eq(null), eq(VISITOR_UUID), eq("guest_sample_report_download_started"), eq("downloaded"), eq("chat"),
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(null),
                eq(Timestamp.from(java.time.Instant.parse("2027-01-02T10:32:37.123Z"))), eq(0), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/guest-events/{visitorId}"), payload.capture(), eq(VISITOR_UUID));
        assertThat(payload.getValue()).containsEntry("occurredAt", "2027-01-02T10:32:37.123Z");
    }

    @Test
    void occurredAtOutsidePythonWindowFallsBackToIngestTime() {
        Map<String, Object> result = service.recordPublic(Map.of(
                "eventType", "guest_sample_report_download_started",
                "outcome", "downloaded",
                "visitorId", VISITOR_UUID,
                "occurredAt", "2020-01-01T00:00:00Z"
        ));

        assertThat(result).doesNotContainKey("occurredAt");
        verify(jdbc).update(contains("INSERT INTO experience_download_event"),
                eq(null), eq(VISITOR_UUID), eq("guest_sample_report_download_started"), eq("downloaded"), eq(null),
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(null),
                eq(null), eq(0), any());
    }

    @Test
    void overlongSafeUtmIsTruncatedAndEventStillStored() {
        String overlong = "周报活动" + "x".repeat(200);
        Map<String, Object> result = service.recordAuthenticated(
                new CurrentUser(42L, "writer", "USER"),
                Map.of(
                        "eventType", "document_download_started",
                        "outcome", "downloaded",
                        "utmTerm", overlong
                )
        );

        assertThat(result).containsEntry("stored", true);
        verify(jdbc).update(contains("INSERT INTO experience_download_event"),
                eq(42L), eq(null), eq("document_download_started"), eq("downloaded"), eq(null),
                eq(null), eq(null), eq(null), eq(null), eq(overlong.substring(0, 128)),
                eq(null), eq(null), eq(0), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), payload.capture(), eq("42"));
        assertThat(payload.getValue()).containsEntry("utmTerm", overlong.substring(0, 128));
    }

    @Test
    void authenticatedDownloadForwardsVisitorIdSoPythonCanLinkGuest() {
        service.recordAuthenticated(
                new CurrentUser(42L, "writer", "USER"),
                Map.of(
                        "eventType", "document_download_started",
                        "outcome", "downloaded",
                        "visitorId", VISITOR_UUID
                )
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), payload.capture(), eq("42"));
        assertThat(payload.getValue()).containsEntry("visitorId", VISITOR_UUID);
    }

    @Test
    void adminAndConfiguredAccountsAreExcludedFromStatsAndMarkedInternalForPython() {
        assertThat(service.isInternalAccount(new CurrentUser(1L, "admin", "ADMIN"))).isTrue();
        assertThat(service.isInternalAccount(new CurrentUser(7L, "QA-Tester", "USER"))).isTrue();
        assertThat(service.isInternalAccount(new CurrentUser(9001L, "listed-id", "USER"))).isTrue();
        assertThat(service.isInternalAccount(new CurrentUser(42L, "writer", "USER"))).isFalse();

        Map<String, Object> result = service.recordAuthenticated(
                new CurrentUser(1L, "admin", "ADMIN"),
                Map.of("eventType", "document_save_succeeded", "outcome", "saved")
        );
        assertThat(result)
                .containsEntry("excludedFromStats", true)
                .containsEntry("firstSaveSucceeded", false);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), payload.capture(), eq("1"));
        assertThat(payload.getValue()).containsEntry("internalAccount", true);
    }

    @Test
    void pythonRejectionStillKeepsJavaRecord() {
        when(ai.postJson(anyString(), any(), any())).thenThrow(new RuntimeException("python unavailable"));
        Map<String, Object> result = service.recordAuthenticated(
                new CurrentUser(42L, "writer", "USER"),
                Map.of("eventType", "document_download_started", "outcome", "downloaded")
        );
        assertThat(result)
                .containsEntry("stored", true)
                .containsEntry("pythonForwarded", false);
    }

    @Test
    void compatibleStartedAndSucceededOutcomesAreCanonicalized() {
        CurrentUser user = new CurrentUser(42L, "writer", "USER");
        assertThat(service.recordAuthenticated(user, Map.of(
                "eventType", "document_download_started",
                "outcome", "started"
        ))).containsEntry("outcome", "downloaded");
        assertThat(service.recordAuthenticated(user, Map.of(
                "eventType", "document_save_succeeded",
                "outcome", "succeeded"
        ))).containsEntry("outcome", "saved");
    }
}
