package com.example.aiapp.experience;

import java.util.Map;
import java.util.Set;

/**
 * 文档下载与保存事件约定。发起下载与确认保存分开记录。
 */
public final class DownloadEventTypes {

    public static final String DOCUMENT_DOWNLOAD_STARTED = "document_download_started";
    public static final String DOCUMENT_SAVE_SUCCEEDED = "document_save_succeeded";
    public static final String DOCUMENT_SAVE_CANCELLED = "document_save_cancelled";
    public static final String DOCUMENT_SAVE_FAILED = "document_save_failed";
    public static final String GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED = "guest_sample_report_download_started";

    public static final String OUTCOME_STARTED = "started";
    public static final String OUTCOME_SUCCEEDED = "succeeded";
    public static final String OUTCOME_CANCELLED = "cancelled";
    public static final String OUTCOME_FAILED = "failed";

    public static final Set<String> ALL = Set.of(
            DOCUMENT_DOWNLOAD_STARTED,
            DOCUMENT_SAVE_SUCCEEDED,
            DOCUMENT_SAVE_CANCELLED,
            DOCUMENT_SAVE_FAILED,
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED
    );

    public static final Set<String> SUCCESS_TYPES = Set.of(
            DOCUMENT_SAVE_SUCCEEDED,
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED
    );

    private static final Map<String, String> EXPECTED_OUTCOME = Map.of(
            DOCUMENT_DOWNLOAD_STARTED, OUTCOME_STARTED,
            DOCUMENT_SAVE_SUCCEEDED, OUTCOME_SUCCEEDED,
            DOCUMENT_SAVE_CANCELLED, OUTCOME_CANCELLED,
            DOCUMENT_SAVE_FAILED, OUTCOME_FAILED,
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED, OUTCOME_STARTED
    );

    private DownloadEventTypes() {
    }

    public static boolean isDownloadEvent(String eventType) {
        return eventType != null && ALL.contains(eventType);
    }

    public static String expectedOutcome(String eventType) {
        return EXPECTED_OUTCOME.get(eventType);
    }

    public static boolean isSuccess(String eventType, String outcome) {
        return SUCCESS_TYPES.contains(eventType) && (
                OUTCOME_SUCCEEDED.equals(outcome) || OUTCOME_STARTED.equals(outcome)
        );
    }
}
