package com.example.aiapp.service;

import com.example.aiapp.config.ExperienceAnalyticsProperties;
import com.example.aiapp.infrastructure.client.AiServiceClient;
import com.example.aiapp.security.CurrentUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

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
        when(jdbc.queryForObject(contains("COUNT(*) FROM experience_download_event"), eq(Integer.class), any(), any(), any()))
                .thenReturn(1);
        when(jdbc.queryForObject(contains("user_id IS NULL"), eq(Integer.class), any(), any()))
                .thenReturn(1);
    }

    @Test
    void authenticatedSaveSuccessKeepsOutcomeAndMarksFirstSuccess() {
        CurrentUser user = new CurrentUser(42L, "writer", "USER");
        Map<String, Object> result = service.recordAuthenticated(user, Map.of(
                "eventType", "document_save_succeeded",
                "outcome", "succeeded",
                "visitorId", "guest-visitor-01",
                "utmSource", "xiaohongshu",
                "utmMedium", "social",
                "utmCampaign", "weekly-report",
                "referrer", "https://www.xiaohongshu.com/explore"
        ));

        assertThat(result)
                .containsEntry("accepted", true)
                .containsEntry("firstSuccess", true)
                .containsEntry("excludedFromStats", false)
                .containsEntry("pythonForwarded", true);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), payload.capture(), eq("42"));
        assertThat(payload.getValue())
                .containsEntry("eventType", "document_save_succeeded")
                .containsEntry("outcome", "succeeded")
                .containsEntry("visitorId", "guest-visitor-01")
                .containsEntry("utmSource", "xiaohongshu")
                .containsEntry("utmMedium", "social")
                .containsEntry("utmCampaign", "weekly-report")
                .containsEntry("referrer", "https://www.xiaohongshu.com/explore");
        verify(acquisition).recordUserFirstTouch(eq(42L), any());
    }

    @Test
    void cancelAndFailureStayDistinctFromStartedDownload() {
        CurrentUser user = new CurrentUser(42L, "writer", "USER");
        service.recordAuthenticated(user, Map.of("eventType", "document_download_started"));
        service.recordAuthenticated(user, Map.of("eventType", "document_save_cancelled", "outcome", "cancelled"));
        service.recordAuthenticated(user, Map.of("eventType", "document_save_failed", "outcome", "failed"));

        verify(ai).postJson(eq("/ai/experience/events/{userId}"), org.mockito.ArgumentMatchers.argThat(payload ->
                "started".equals(payload.get("outcome"))), eq("42"));
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), org.mockito.ArgumentMatchers.argThat(payload ->
                "cancelled".equals(payload.get("outcome"))), eq("42"));
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), org.mockito.ArgumentMatchers.argThat(payload ->
                "failed".equals(payload.get("outcome"))), eq("42"));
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
    void publicDownloadRequiresStableVisitorIdAndDoesNotUseAnonymousAuth() {
        assertThatThrownBy(() -> service.recordPublic(Map.of(
                "eventType", "guest_sample_report_download_started"
        ))).isInstanceOf(ResponseStatusException.class);

        Map<String, Object> result = service.recordPublic(Map.of(
                "eventType", "guest_sample_report_download_started",
                "visitorId", "guest-visitor-02",
                "utmSource", "xiaohongshu"
        ));

        assertThat(result).containsEntry("firstSuccess", true);
        verify(ai).postJson(eq("/ai/experience/events/{userId}"), any(), eq("guest:guest-visitor-02"));
        verify(ai, never()).postJson(anyString(), any(), eq("anonymous-auth"));
    }

    @Test
    void adminAndConfiguredAccountsAreExcludedFromStats() {
        assertThat(service.isInternalAccount(new CurrentUser(1L, "admin", "ADMIN"))).isTrue();
        assertThat(service.isInternalAccount(new CurrentUser(7L, "QA-Tester", "USER"))).isTrue();
        assertThat(service.isInternalAccount(new CurrentUser(9001L, "listed-id", "USER"))).isTrue();
        assertThat(service.isInternalAccount(new CurrentUser(42L, "writer", "USER"))).isFalse();

        Map<String, Object> result = service.recordAuthenticated(
                new CurrentUser(1L, "admin", "ADMIN"),
                Map.of("eventType", "document_save_succeeded", "outcome", "succeeded")
        );
        assertThat(result)
                .containsEntry("excludedFromStats", true)
                .containsEntry("firstSuccess", false);
    }

    @Test
    void pythonRejectionStillKeepsJavaRecord() {
        when(ai.postJson(anyString(), any(), any())).thenThrow(new RuntimeException("python unavailable"));
        Map<String, Object> result = service.recordAuthenticated(
                new CurrentUser(42L, "writer", "USER"),
                Map.of("eventType", "document_download_started")
        );
        assertThat(result)
                .containsEntry("stored", true)
                .containsEntry("pythonForwarded", false);
    }
}
