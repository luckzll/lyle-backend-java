package com.example.aiapp.experience;

/**
 * 访客免费生成周报的输入与结果约定。
 */
public final class GuestWeeklyReportLimits {

    public static final int MIN_NOTES_LENGTH = 20;
    public static final int MAX_NOTES_LENGTH = 4000;
    public static final int RESERVATION_TIMEOUT_SECONDS = 180;
    public static final String PYTHON_GENERATE_PATH = "/ai/experience/guest-weekly-reports/{visitorId}";
    public static final String PYTHON_QUOTA_PATH = "/ai/experience/guest-weekly-reports/{visitorId}/quota";
    public static final String DEFAULT_TITLE = "周会纪要整理成周报";
    public static final String DEFAULT_FILENAME = "周会纪要整理成周报.md";
    public static final String SECTION_PROGRESS = "本周进展";
    public static final String SECTION_BLOCKERS = "阻塞项";
    public static final String SECTION_NEXT_PLAN = "下周计划";

    private GuestWeeklyReportLimits() {
    }
}
