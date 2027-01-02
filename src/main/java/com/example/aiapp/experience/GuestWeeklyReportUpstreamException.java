package com.example.aiapp.experience;

/**
 * Python 访客周报接口的上游错误。只保留状态码和错误码，不携带纪要或周报正文。
 */
public class GuestWeeklyReportUpstreamException extends RuntimeException {

    private final int status;
    private final String pythonCode;

    public GuestWeeklyReportUpstreamException(int status, String pythonCode) {
        super("Guest weekly report upstream error");
        this.status = status;
        this.pythonCode = pythonCode == null ? "" : pythonCode;
    }

    public int status() {
        return status;
    }

    public String pythonCode() {
        return pythonCode;
    }
}
