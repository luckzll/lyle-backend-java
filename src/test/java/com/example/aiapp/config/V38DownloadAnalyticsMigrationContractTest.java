package com.example.aiapp.config;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class V38DownloadAnalyticsMigrationContractTest {

    @Test
    void migrationOnlyAddsDownloadAndAcquisitionTables() throws Exception {
        String sql;
        try (var stream = V38DownloadAnalyticsMigrationContractTest.class.getResourceAsStream(
                "/db/migration/V38__add_download_events_and_acquisition_source.sql")) {
            assertThat(stream).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("CREATE TABLE experience_download_event")
                .contains("CREATE TABLE experience_acquisition_source")
                .contains("visitor_id VARCHAR(64)")
                .contains("utm_source VARCHAR(128)")
                .contains("occurred_at DATETIME(6)")
                .contains("excluded_from_stats")
                .contains("UNIQUE KEY uk_acquisition_subject")
                .doesNotContain("DROP TABLE")
                .doesNotContain("DROP COLUMN")
                .doesNotContain("ALTER TABLE app_user");
    }
}
