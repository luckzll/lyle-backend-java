package com.example.aiapp.experience;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnalyticsFieldSanitizerTest {

    @Test
    void visitorIdRejectsSharedAnonymousAuthBucket() {
        assertThatThrownBy(() -> AnalyticsFieldSanitizer.visitorId("anonymous-auth", true))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(AnalyticsFieldSanitizer.visitorId("guest-visitor-01", true)).isEqualTo("guest-visitor-01");
        assertThat(AnalyticsFieldSanitizer.visitorId("550e8400-e29b-41d4-a716-446655440000", true))
                .isEqualTo("550e8400-e29b-41d4-a716-446655440000");
    }

    @Test
    void visitorIdRejectsColonAndKeepsLengthBounds() {
        assertThatThrownBy(() -> AnalyticsFieldSanitizer.visitorId("guest:visitor-01", true))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> AnalyticsFieldSanitizer.visitorId("short", true))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(AnalyticsFieldSanitizer.visitorId("a".repeat(64), true)).hasSize(64);
        assertThatThrownBy(() -> AnalyticsFieldSanitizer.visitorId("a".repeat(65), true))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void overlongSafeUtmIsTruncatedTo128AndChineseIsKept() {
        String overlong = "周报" + "a".repeat(200);
        String truncated = AnalyticsFieldSanitizer.utm(overlong);
        assertThat(truncated).hasSize(128).startsWith("周报");
        assertThat(AnalyticsFieldSanitizer.utm("小红书周报")).isEqualTo("小红书周报");
    }

    @Test
    void referrerDropsCredentialsAndKeepsHostPath() {
        assertThat(AnalyticsFieldSanitizer.referrer("https://user:secret@www.xiaohongshu.com/explore?utm_source=xiaohongshu"))
                .isEqualTo("https://www.xiaohongshu.com/explore?utm_source=xiaohongshu");
    }
}
