package com.example.aiapp.experience;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DownloadEventTypesTest {

    @Test
    void frontendOutcomesAreAcceptedAndCanonicalized() {
        assertThat(DownloadEventTypes.isAllowedOutcome("document_download_started", "downloaded")).isTrue();
        assertThat(DownloadEventTypes.isAllowedOutcome("document_save_succeeded", "saved")).isTrue();
        assertThat(DownloadEventTypes.isAllowedOutcome("guest_sample_report_download_started", "failed")).isTrue();
        assertThat(DownloadEventTypes.canonicalOutcome("document_download_started", "started")).isEqualTo("downloaded");
        assertThat(DownloadEventTypes.canonicalOutcome("document_save_succeeded", "succeeded")).isEqualTo("saved");
    }

    @Test
    void pythonForwardingFieldsMatchDownloadContract() {
        assertThat(DownloadEventTypes.pythonStatus("document_download_started", "downloaded")).isEqualTo("downloaded");
        assertThat(DownloadEventTypes.pythonActionType("document_download_started")).isEqualTo("download");
        assertThat(DownloadEventTypes.pythonStatus("document_save_succeeded", "saved")).isEqualTo("saved");
        assertThat(DownloadEventTypes.pythonActionType("document_save_cancelled")).isEqualTo("cancel");
        assertThat(DownloadEventTypes.pythonActionType("document_save_failed")).isEqualTo("save");
        assertThat(DownloadEventTypes.pythonPage("guest_sample_report_download_started", "chat")).isEqualTo("guest");
        assertThat(DownloadEventTypes.pythonStatus("guest_sample_report_download_started", "failed")).isEqualTo("failed");
        assertThat(DownloadEventTypes.pythonPage("document_download_started", "dashboard")).isEqualTo("chat");
    }
}
