package com.example.aiapp.experience;

import org.springframework.http.HttpStatus;

/**
 * 访客免费生成周报的明确错误。消息不含纪要或周报正文。
 */
public class GuestWeeklyReportException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final boolean loginRequired;
    private final boolean quotaConsumed;

    public GuestWeeklyReportException(
            HttpStatus status,
            String code,
            String message,
            boolean loginRequired,
            boolean quotaConsumed
    ) {
        super(message);
        this.status = status;
        this.code = code;
        this.loginRequired = loginRequired;
        this.quotaConsumed = quotaConsumed;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public boolean loginRequired() {
        return loginRequired;
    }

    public boolean quotaConsumed() {
        return quotaConsumed;
    }
}
