package com.example.aiapp.service;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.aiapp.experience.GuestWeeklyReportException;
import com.example.aiapp.experience.GuestWeeklyReportLimits;
import com.example.aiapp.experience.GuestWeeklyReportUpstreamException;
import com.example.aiapp.infrastructure.client.AiServiceClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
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

class GuestWeeklyReportServiceTest {

    private static final String VISITOR_ID = "guest-visitor-01";
    private static final String NOTES = "本周完成访客首页评审，文档解析偶发超时，下周补齐下载验收。";
    private static final String MARKDOWN = """
            # 周会纪要整理成周报

            ## 本周进展
            - 完成访客首页评审

            ## 阻塞项
            - 文档解析偶发超时

            ## 下周计划
            - 补齐下载验收
            """;

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AiServiceClient ai = mock(AiServiceClient.class);
    private GuestWeeklyReportService service;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        service = new GuestWeeklyReportService(jdbc, ai);
        when(jdbc.update(contains("INSERT INTO guest_weekly_report_quota"), any(), any(), any())).thenReturn(1);
        when(jdbc.update(contains("UPDATE guest_weekly_report_quota"), any(), any(), any())).thenReturn(1);
        when(jdbc.update(contains("DELETE FROM guest_weekly_report_quota"), anyString())).thenReturn(1);
        when(jdbc.update(contains("INSERT INTO guest_weekly_report_generation"), any(), any(), any(), any(), any(), any()))
                .thenReturn(1);
        logs = new ListAppender<>();
        logs.start();
        ((Logger) LoggerFactory.getLogger(GuestWeeklyReportService.class)).addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        ((Logger) LoggerFactory.getLogger(GuestWeeklyReportService.class)).detachAppender(logs);
    }

    @Test
    void guestCanGenerateOnceWithoutLoginEmailOrCaptcha() {
        when(ai.generateGuestWeeklyReport(VISITOR_ID, NOTES)).thenReturn(pythonReport());

        Map<String, Object> result = service.generate(Map.of(
                "visitorId", VISITOR_ID,
                "notes", NOTES
        ));

        assertThat(result)
                .containsEntry("succeeded", true)
                .containsEntry("guestFree", true)
                .containsEntry("loginRequiredForNextGeneration", true)
                .containsEntry("loginPromptAfterDownload", true);
        assertThat(result.get("markdown").toString().trim()).isEqualTo(MARKDOWN.trim());
        assertThat(result.get("progress").toString()).contains("完成访客首页评审");
        verify(ai).generateGuestWeeklyReport(VISITOR_ID, NOTES);
        verify(ai, never()).generateGuestWeeklyReport(eq("anonymous-auth"), anyString());
        ArgumentCaptor<Object> generationArgs = ArgumentCaptor.forClass(Object.class);
        verify(jdbc).update(
                contains("INSERT INTO guest_weekly_report_generation"),
                eq(VISITOR_ID),
                eq("succeeded"),
                eq(NOTES.length()),
                eq(null),
                eq(1),
                generationArgs.capture()
        );
        assertThat(generationArgs.getAllValues()).noneMatch(value -> String.valueOf(value).contains(NOTES));
        assertLogsDoNotContainNotesOrReport();
    }

    @Test
    void secondFreeGenerationForSameVisitorIsRejected() {
        when(jdbc.update(contains("INSERT INTO guest_weekly_report_quota"), any(), any(), any()))
                .thenThrow(new DuplicateKeyException("duplicate visitor"));
        stubQuota("succeeded");

        assertThatThrownBy(() -> service.generate(Map.of("visitorId", VISITOR_ID, "notes", NOTES)))
                .isInstanceOf(GuestWeeklyReportException.class)
                .satisfies(error -> {
                    GuestWeeklyReportException exception = (GuestWeeklyReportException) error;
                    assertThat(exception.code()).isEqualTo("GUEST_FREE_GENERATION_USED");
                    assertThat(exception.loginRequired()).isTrue();
                    assertThat(exception.getMessage()).contains("请登录");
                });
        verify(ai, never()).generateGuestWeeklyReport(anyString(), anyString());
    }

    @Test
    void overlongNotesAreRejectedWithoutCallingPython() {
        String overlong = "纪".repeat(GuestWeeklyReportLimits.MAX_NOTES_LENGTH + 1);

        assertThatThrownBy(() -> service.generate(Map.of("visitorId", VISITOR_ID, "notes", overlong)))
                .isInstanceOf(GuestWeeklyReportException.class)
                .satisfies(error -> {
                    GuestWeeklyReportException exception = (GuestWeeklyReportException) error;
                    assertThat(exception.code()).isEqualTo("NOTES_TOO_LONG");
                    assertThat(exception.quotaConsumed()).isFalse();
                    assertThat(exception.getMessage()).contains("4000");
                });
        verify(ai, never()).generateGuestWeeklyReport(anyString(), anyString());
        verify(jdbc, never()).update(contains("INSERT INTO guest_weekly_report_quota"), any(), any(), any());
    }

    @Test
    void generationFailureIsExplicitAndDoesNotConsumeFreeQuota() {
        when(ai.generateGuestWeeklyReport(VISITOR_ID, NOTES)).thenThrow(new IllegalStateException("upstream down"));

        assertThatThrownBy(() -> service.generate(Map.of("visitorId", VISITOR_ID, "notes", NOTES)))
                .isInstanceOf(GuestWeeklyReportException.class)
                .satisfies(error -> {
                    GuestWeeklyReportException exception = (GuestWeeklyReportException) error;
                    assertThat(exception.code()).isEqualTo("GUEST_GENERATION_FAILED");
                    assertThat(exception.quotaConsumed()).isFalse();
                    assertThat(exception.getMessage()).contains("不会占用免费次数");
                });
        verify(jdbc).update(contains("DELETE FROM guest_weekly_report_quota"), eq(VISITOR_ID));
        verify(jdbc).update(
                contains("INSERT INTO guest_weekly_report_generation"),
                eq(VISITOR_ID),
                eq("failed"),
                eq(NOTES.length()),
                eq("GUEST_GENERATION_FAILED"),
                eq(0),
                any()
        );
        verify(jdbc, never()).update(contains("SET status = 'succeeded'"), any(), any(), any());
        assertLogsDoNotContainNotesOrReport();
    }

    @Test
    void incompleteReportIsFailureAndDoesNotConsumeQuota() {
        when(ai.generateGuestWeeklyReport(VISITOR_ID, NOTES)).thenReturn(Map.of(
                "markdown", "# 只有标题，没有三段结构"
        ));

        assertThatThrownBy(() -> service.generate(Map.of("visitorId", VISITOR_ID, "notes", NOTES)))
                .isInstanceOf(GuestWeeklyReportException.class)
                .extracting(error -> ((GuestWeeklyReportException) error).code())
                .isEqualTo("GUEST_GENERATION_INCOMPLETE");
        verify(jdbc).update(contains("DELETE FROM guest_weekly_report_quota"), eq(VISITOR_ID));
        verify(jdbc, never()).update(contains("SET status = 'succeeded'"), any(), any(), any());
    }

    @Test
    void anonymousAuthVisitorIdIsRejected() {
        assertThatThrownBy(() -> service.generate(Map.of("visitorId", "anonymous-auth", "notes", NOTES)))
                .isInstanceOf(GuestWeeklyReportException.class)
                .extracting(error -> ((GuestWeeklyReportException) error).code())
                .isEqualTo("VISITOR_ID_INVALID");
        verify(ai, never()).generateGuestWeeklyReport(anyString(), anyString());
    }

    @Test
    void quotaReportsServerSideFreeGenerationState() {
        stubQuota("succeeded");

        Map<String, Object> quota = service.quota(VISITOR_ID);

        assertThat(quota)
                .containsEntry("freeGenerationAvailable", false)
                .containsEntry("remainingFreeGenerations", 0)
                .containsEntry("used", true)
                .containsEntry("loginRequired", true)
                .containsEntry("minNotesLength", 20)
                .containsEntry("maxNotesLength", 4000);
    }

    @Test
    void notesShorterThanTwentyCharsAreRejectedWithoutConsumingQuota() {
        assertThatThrownBy(() -> service.generate(Map.of("visitorId", VISITOR_ID, "notes", "纪".repeat(19))))
                .isInstanceOf(GuestWeeklyReportException.class)
                .satisfies(error -> {
                    GuestWeeklyReportException exception = (GuestWeeklyReportException) error;
                    assertThat(exception.code()).isEqualTo("NOTES_TOO_SHORT");
                    assertThat(exception.quotaConsumed()).isFalse();
                });
        verify(ai, never()).generateGuestWeeklyReport(anyString(), anyString());
        verify(jdbc, never()).update(contains("INSERT INTO guest_weekly_report_quota"), any(), any(), any());
    }

    @Test
    void notesOfTwentyAndFourThousandCharsAreAccepted() {
        String minNotes = "纪".repeat(20);
        String maxNotes = "纪".repeat(4000);
        when(ai.generateGuestWeeklyReport(VISITOR_ID, minNotes)).thenReturn(pythonReport());
        when(ai.generateGuestWeeklyReport(VISITOR_ID, maxNotes)).thenReturn(pythonReport());

        assertThat(service.generate(Map.of("visitorId", VISITOR_ID, "notes", minNotes)))
                .containsEntry("succeeded", true);
        assertThat(service.generate(Map.of("visitorId", VISITOR_ID, "notes", "  " + maxNotes + "  ")))
                .containsEntry("succeeded", true);
    }

    @Test
    void pythonNextWeekSectionsAreMappedIntoThePublicReport() {
        when(ai.generateGuestWeeklyReport(VISITOR_ID, NOTES)).thenReturn(Map.of(
                "markdown", MARKDOWN,
                "sections", Map.of(
                        "progress", java.util.List.of("完成访客首页评审"),
                        "blockers", java.util.List.of("文档解析偶发超时"),
                        "nextWeek", java.util.List.of("补齐下载验收")
                )
        ));

        Map<String, Object> result = service.generate(Map.of("visitorId", VISITOR_ID, "notes", NOTES));

        assertThat(result.get("nextWeek").toString()).contains("补齐下载验收");
        assertThat(result.get("nextPlan").toString()).contains("补齐下载验收");
        @SuppressWarnings("unchecked")
        Map<String, Object> sections = (Map<String, Object>) result.get("sections");
        assertThat(sections.get("nextWeek").toString()).contains("补齐下载验收");
        verify(ai).generateGuestWeeklyReport(VISITOR_ID, NOTES);
    }

    @Test
    void pythonLoginRequiredIsMappedToFreeGenerationUsed() {
        when(ai.generateGuestWeeklyReport(VISITOR_ID, NOTES))
                .thenThrow(new GuestWeeklyReportUpstreamException(409, "login_required"));

        assertThatThrownBy(() -> service.generate(Map.of("visitorId", VISITOR_ID, "notes", NOTES)))
                .isInstanceOf(GuestWeeklyReportException.class)
                .satisfies(error -> {
                    GuestWeeklyReportException exception = (GuestWeeklyReportException) error;
                    assertThat(exception.code()).isEqualTo("GUEST_FREE_GENERATION_USED");
                    assertThat(exception.status().value()).isEqualTo(409);
                    assertThat(exception.loginRequired()).isTrue();
                    assertThat(exception.quotaConsumed()).isTrue();
                });
        verify(jdbc).update(contains("SET status = 'succeeded'"), any(), any(), eq(VISITOR_ID));
        verify(jdbc, never()).update(contains("DELETE FROM guest_weekly_report_quota"), eq(VISITOR_ID));
    }

    @Test
    void pythonGenerationInProgressIsNotTreatedAsQuotaUsed() {
        when(ai.generateGuestWeeklyReport(VISITOR_ID, NOTES))
                .thenThrow(new GuestWeeklyReportUpstreamException(409, "generation_in_progress"));

        assertThatThrownBy(() -> service.generate(Map.of("visitorId", VISITOR_ID, "notes", NOTES)))
                .isInstanceOf(GuestWeeklyReportException.class)
                .satisfies(error -> {
                    GuestWeeklyReportException exception = (GuestWeeklyReportException) error;
                    assertThat(exception.code()).isEqualTo("GUEST_GENERATION_IN_PROGRESS");
                    assertThat(exception.status().value()).isEqualTo(409);
                    assertThat(exception.loginRequired()).isFalse();
                    assertThat(exception.quotaConsumed()).isFalse();
                });
        verify(jdbc).update(contains("DELETE FROM guest_weekly_report_quota"), eq(VISITOR_ID));
        verify(jdbc, never()).update(contains("SET status = 'succeeded'"), any(), any(), any());
    }

    private Map<String, Object> pythonReport() {
        return Map.of(
                "title", "周会纪要整理成周报",
                "filename", "周会纪要整理成周报.md",
                "markdown", MARKDOWN,
                "progress", "- 完成访客首页评审",
                "blockers", "- 文档解析偶发超时",
                "nextPlan", "- 补齐下载验收"
        );
    }

    @SuppressWarnings("unchecked")
    private void stubQuota(String status) {
        when(jdbc.queryForObject(contains("FROM guest_weekly_report_quota"), any(RowMapper.class), eq(VISITOR_ID)))
                .thenAnswer(invocation -> {
                    RowMapper<Object> mapper = invocation.getArgument(1);
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getString("status")).thenReturn(status);
                    when(rs.getTimestamp("reserved_at")).thenReturn(Timestamp.valueOf(LocalDateTime.now()));
                    return mapper.mapRow(rs, 0);
                });
    }

    private void assertLogsDoNotContainNotesOrReport() {
        List<String> messages = logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        assertThat(messages).isNotEmpty();
        assertThat(messages).allMatch(message ->
                !message.contains(NOTES)
                        && !message.contains("完成访客首页评审")
                        && !message.contains(MARKDOWN)
        );
        assertThat(messages.stream().anyMatch(message -> message.contains("guestFree=true"))).isTrue();
    }
}
