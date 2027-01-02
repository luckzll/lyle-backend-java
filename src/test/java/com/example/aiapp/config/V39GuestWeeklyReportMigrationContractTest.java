package com.example.aiapp.config;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class V39GuestWeeklyReportMigrationContractTest {

    @Test
    void migrationOnlyAddsGuestWeeklyReportTables() throws Exception {
        String sql;
        try (var stream = V39GuestWeeklyReportMigrationContractTest.class.getResourceAsStream(
                "/db/migration/V39__add_guest_weekly_report_generation.sql")) {
            assertThat(stream).isNotNull();
            sql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertThat(sql)
                .contains("CREATE TABLE guest_weekly_report_quota")
                .contains("CREATE TABLE guest_weekly_report_generation")
                .contains("visitor_id VARCHAR(64)")
                .contains("guest_free")
                .contains("input_length")
                .doesNotContain("notes")
                .doesNotContain("markdown")
                .doesNotContain("DROP TABLE")
                .doesNotContain("DROP COLUMN")
                .doesNotContain("ALTER TABLE");

        Path v38 = Path.of("src/main/resources/db/migration/V38__add_download_events_and_acquisition_source.sql");
        assertThat(Files.exists(v38)).isTrue();
        assertThat(Files.readString(v38)).contains("experience_download_event");
        assertThat(Files.exists(Path.of("src/main/resources/db/migration/V38__add_guest_weekly_report_generation.sql")))
                .isFalse();
    }
}
