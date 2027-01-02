package com.example.aiapp.experience;

import java.util.Map;
import java.util.Set;

/**
 * 文档下载与保存事件约定。发起下载与确认保存分开记录。
 * 前端实际 outcome 为 downloaded/saved/cancelled/failed；started/succeeded 仅作兼容。
 */
public final class DownloadEventTypes {

    public static final String DOCUMENT_DOWNLOAD_STARTED = "document_download_started";
    public static final String DOCUMENT_SAVE_SUCCEEDED = "document_save_succeeded";
    public static final String DOCUMENT_SAVE_CANCELLED = "document_save_cancelled";
    public static final String DOCUMENT_SAVE_FAILED = "document_save_failed";
    public static final String GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED = "guest_sample_report_download_started";

    public static final String OUTCOME_DOWNLOADED = "downloaded";
    public static final String OUTCOME_SAVED = "saved";
    public static final String OUTCOME_STARTED = "started";
    public static final String OUTCOME_SUCCEEDED = "succeeded";
    public static final String OUTCOME_CANCELLED = "cancelled";
    public static final String OUTCOME_FAILED = "failed";

    public static final String PYTHON_PAGE_GUEST = "guest";
    public static final Set<String> PYTHON_DOWNLOAD_PAGES = Set.of("chat", "execution-center", "guest");

    public static final Set<String> ALL = Set.of(
            DOCUMENT_DOWNLOAD_STARTED,
            DOCUMENT_SAVE_SUCCEEDED,
            DOCUMENT_SAVE_CANCELLED,
            DOCUMENT_SAVE_FAILED,
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED
    );

    private static final Map<String, Set<String>> ALLOWED_OUTCOMES = Map.of(
            DOCUMENT_DOWNLOAD_STARTED, Set.of(OUTCOME_DOWNLOADED, OUTCOME_STARTED),
            DOCUMENT_SAVE_SUCCEEDED, Set.of(OUTCOME_SAVED, OUTCOME_SUCCEEDED),
            DOCUMENT_SAVE_CANCELLED, Set.of(OUTCOME_CANCELLED),
            DOCUMENT_SAVE_FAILED, Set.of(OUTCOME_FAILED),
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED, Set.of(OUTCOME_DOWNLOADED, OUTCOME_STARTED, OUTCOME_FAILED)
    );

    private static final Map<String, String> CANONICAL_OUTCOME = Map.of(
            DOCUMENT_DOWNLOAD_STARTED, OUTCOME_DOWNLOADED,
            DOCUMENT_SAVE_SUCCEEDED, OUTCOME_SAVED,
            DOCUMENT_SAVE_CANCELLED, OUTCOME_CANCELLED,
            DOCUMENT_SAVE_FAILED, OUTCOME_FAILED,
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED, OUTCOME_DOWNLOADED
    );

    private static final Map<String, String> PYTHON_STATUS = Map.of(
            DOCUMENT_DOWNLOAD_STARTED, OUTCOME_DOWNLOADED,
            DOCUMENT_SAVE_SUCCEEDED, OUTCOME_SAVED,
            DOCUMENT_SAVE_CANCELLED, OUTCOME_CANCELLED,
            DOCUMENT_SAVE_FAILED, OUTCOME_FAILED,
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED, OUTCOME_DOWNLOADED
    );

    private static final Map<String, String> PYTHON_ACTION = Map.of(
            DOCUMENT_DOWNLOAD_STARTED, "download",
            DOCUMENT_SAVE_SUCCEEDED, "save",
            DOCUMENT_SAVE_CANCELLED, "cancel",
            DOCUMENT_SAVE_FAILED, "save",
            GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED, "sample_report"
    );

    private DownloadEventTypes() {
    }

    public static boolean isDownloadEvent(String eventType) {
        return eventType != null && ALL.contains(eventType);
    }

    public static String defaultOutcome(String eventType) {
        return CANONICAL_OUTCOME.get(eventType);
    }

    public static boolean isAllowedOutcome(String eventType, String outcome) {
        Set<String> allowed = ALLOWED_OUTCOMES.get(eventType);
        return allowed != null && allowed.contains(outcome);
    }

    public static String canonicalOutcome(String eventType, String outcome) {
        if (DOCUMENT_DOWNLOAD_STARTED.equals(eventType) && OUTCOME_STARTED.equals(outcome)) {
            return OUTCOME_DOWNLOADED;
        }
        if (DOCUMENT_SAVE_SUCCEEDED.equals(eventType) && OUTCOME_SUCCEEDED.equals(outcome)) {
            return OUTCOME_SAVED;
        }
        if (GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED.equals(eventType) && OUTCOME_STARTED.equals(outcome)) {
            return OUTCOME_DOWNLOADED;
        }
        return outcome;
    }

    public static String pythonStatus(String eventType, String canonicalOutcome) {
        if (GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED.equals(eventType) && OUTCOME_FAILED.equals(canonicalOutcome)) {
            return OUTCOME_FAILED;
        }
        return PYTHON_STATUS.get(eventType);
    }

    public static String pythonActionType(String eventType) {
        return PYTHON_ACTION.get(eventType);
    }

    public static String pythonPage(String eventType, String page) {
        if (GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED.equals(eventType)) {
            return PYTHON_PAGE_GUEST;
        }
        if (page != null && PYTHON_DOWNLOAD_PAGES.contains(page)) {
            return page;
        }
        return "chat";
    }

    public static boolean isDownloadStartedSuccess(String eventType, String outcome) {
        return DOCUMENT_DOWNLOAD_STARTED.equals(eventType)
                && (OUTCOME_DOWNLOADED.equals(outcome) || OUTCOME_STARTED.equals(outcome));
    }

    public static boolean isSaveSucceeded(String eventType, String outcome) {
        return DOCUMENT_SAVE_SUCCEEDED.equals(eventType)
                && (OUTCOME_SAVED.equals(outcome) || OUTCOME_SUCCEEDED.equals(outcome));
    }

    public static boolean isGuestSampleDownloaded(String eventType, String outcome) {
        return GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED.equals(eventType)
                && (OUTCOME_DOWNLOADED.equals(outcome) || OUTCOME_STARTED.equals(outcome));
    }

    public static boolean pythonAcceptsGuestSample(String eventType, String outcome) {
        return !GUEST_SAMPLE_REPORT_DOWNLOAD_STARTED.equals(eventType) || !OUTCOME_FAILED.equals(outcome);
    }
}
