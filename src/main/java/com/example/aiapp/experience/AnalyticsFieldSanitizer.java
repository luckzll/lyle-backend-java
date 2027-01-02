package com.example.aiapp.experience;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 清洗访客标识和来源字段，避免把任意文本写入统计。
 */
public final class AnalyticsFieldSanitizer {

    static final int UTM_MAX_LENGTH = 128;
    private static final Pattern VISITOR_ID = Pattern.compile("^[A-Za-z0-9._-]{8,64}$");
    private static final Pattern SAFE_TOKEN = Pattern.compile("^[\\p{L}\\p{N}._~:/?#\\[\\]@!$&'()*+,;=% -]{1,512}$");

    private AnalyticsFieldSanitizer() {
    }

    public static String visitorId(String value, boolean required) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            if (required) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "visitorId is required");
            }
            return null;
        }
        if ("anonymous-auth".equalsIgnoreCase(trimmed) || !VISITOR_ID.matcher(trimmed).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "visitorId is invalid");
        }
        return trimmed;
    }

    public static String utm(String value) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        if (trimmed.length() > UTM_MAX_LENGTH) {
            trimmed = trimmed.substring(0, UTM_MAX_LENGTH);
        }
        if (!SAFE_TOKEN.matcher(trimmed).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "analytics field is invalid");
        }
        return trimmed;
    }

    public static String referrer(String value) {
        String trimmed = bounded(value, 512);
        if (trimmed == null) {
            return null;
        }
        try {
            URI uri = URI.create(trimmed);
            if (uri.getScheme() != null && uri.getHost() != null) {
                StringBuilder cleaned = new StringBuilder();
                cleaned.append(uri.getScheme().toLowerCase(Locale.ROOT)).append("://").append(uri.getHost());
                if (uri.getPort() > 0) {
                    cleaned.append(':').append(uri.getPort());
                }
                if (uri.getRawPath() != null) {
                    cleaned.append(uri.getRawPath());
                }
                if (uri.getRawQuery() != null) {
                    cleaned.append('?').append(uri.getRawQuery());
                }
                return bounded(cleaned.toString(), 512);
            }
        } catch (IllegalArgumentException ignored) {
            // Keep a sanitized non-URL referrer rather than dropping Xiaohongshu in-app values.
        }
        return trimmed;
    }

    public static String page(String value) {
        return bounded(value, 64);
    }

    public static String outcome(String value) {
        return bounded(value, 32);
    }

    private static String bounded(String value, int max) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        if (trimmed.length() > max || !SAFE_TOKEN.matcher(trimmed).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "analytics field is invalid");
        }
        return trimmed;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
