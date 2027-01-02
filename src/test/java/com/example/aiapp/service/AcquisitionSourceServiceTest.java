package com.example.aiapp.service;

import com.example.aiapp.domain.dto.AcquisitionSourceDTO;
import com.example.aiapp.infrastructure.client.AiServiceClient;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AcquisitionSourceServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AiServiceClient ai = mock(AiServiceClient.class);
    private final AcquisitionSourceService service = new AcquisitionSourceService(jdbc, ai);

    @Test
    void firstVisitStoresXiaohongshuSourceAgainstVisitorAndForwardsToPython() {
        when(ai.postJson(anyString(), any(), any())).thenReturn(Map.of("accepted", true));
        service.recordVisitorFirstTouch(new AcquisitionSourceDTO(
                "guest-visitor-01", "xiaohongshu", "social", "weekly-report", "note-a", "周报",
                "https://www.xiaohongshu.com/explore"
        ));

        verify(jdbc).update(anyString(), eq("visitor"), eq("guest-visitor-01"), eq("guest-visitor-01"),
                eq("xiaohongshu"), eq("social"), eq("weekly-report"), eq("note-a"), eq("周报"),
                eq("https://www.xiaohongshu.com/explore"), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/guest-acquisition/{visitorId}"), payload.capture(), eq("guest-visitor-01"));
        assertThat(payload.getValue())
                .containsEntry("utmSource", "xiaohongshu")
                .containsEntry("visitorId", "guest-visitor-01")
                .containsEntry("referrer", "https://www.xiaohongshu.com/explore");
    }

    @Test
    void userWithoutCampaignCopiesVisitorFirstTouchAndLinksGuestOnPython() {
        when(ai.postJson(anyString(), any(), any())).thenReturn(Map.of("accepted", true, "linkedGuest", true));
        when(jdbc.query(anyString(), any(RowMapper.class), eq("guest-visitor-01"))).thenReturn(List.of(
                new AcquisitionSourceDTO("guest-visitor-01", "xiaohongshu", "social", "weekly-report", null, null, null)
        ));

        service.recordUserFirstTouch(42L, new AcquisitionSourceDTO(
                "guest-visitor-01", null, null, null, null, null, null
        ));

        verify(jdbc, never()).update(anyString(), eq("visitor"), eq("guest-visitor-01"), eq("guest-visitor-01"),
                eq(null), eq(null), eq(null), eq(null), eq(null), eq(null), any());
        verify(jdbc).update(anyString(), eq("user"), eq("42"), eq("guest-visitor-01"),
                eq("xiaohongshu"), eq("social"), eq("weekly-report"), eq(null), eq(null), eq(null), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/acquisition/{userId}"), payload.capture(), eq("42"));
        assertThat(payload.getValue())
                .containsEntry("visitorId", "guest-visitor-01")
                .containsEntry("utmSource", "xiaohongshu")
                .containsEntry("utmCampaign", "weekly-report");
    }

    @Test
    void overlongSafeUtmIsTruncatedAndFirstTouchStillStored() {
        when(ai.postJson(anyString(), any(), any())).thenReturn(Map.of("accepted", true));
        String overlong = "周报" + "a".repeat(200);
        service.recordVisitorFirstTouch(new AcquisitionSourceDTO(
                "guest-visitor-01", "xiaohongshu", "social", "weekly-report", "note-a", overlong,
                "https://www.xiaohongshu.com/explore"
        ));

        verify(jdbc).update(anyString(), eq("visitor"), eq("guest-visitor-01"), eq("guest-visitor-01"),
                eq("xiaohongshu"), eq("social"), eq("weekly-report"), eq("note-a"), eq(overlong.substring(0, 128)),
                eq("https://www.xiaohongshu.com/explore"), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> payload = ArgumentCaptor.forClass(Map.class);
        verify(ai).postJson(eq("/ai/experience/guest-acquisition/{visitorId}"), payload.capture(), eq("guest-visitor-01"));
        assertThat(payload.getValue()).containsEntry("utmTerm", overlong.substring(0, 128));
    }

    @Test
    void emptyLoginSourceDoesNotCreateUserAttribution() {
        service.recordUserFirstTouch(42L, AcquisitionSourceDTO.empty());
        verify(jdbc, never()).update(anyString(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(ai, never()).postJson(anyString(), any(), any());
    }
}
