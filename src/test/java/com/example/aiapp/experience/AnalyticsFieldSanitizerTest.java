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
    void referrerDropsCredentialsAndKeepsHostPath() {
        assertThat(AnalyticsFieldSanitizer.referrer("https://user:secret@www.xiaohongshu.com/explore?utm_source=xiaohongshu"))
                .isEqualTo("https://www.xiaohongshu.com/explore?utm_source=xiaohongshu");
    }
}
