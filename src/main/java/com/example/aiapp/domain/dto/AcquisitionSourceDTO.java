package com.example.aiapp.domain.dto;

import jakarta.validation.constraints.Size;

/**
 * 注册、登录或首次访问时可选的来源字段。全部可空，旧客户端不受影响。
 */
public record AcquisitionSourceDTO(
        @Size(max = 64) String visitorId,
        @Size(max = 128) String utmSource,
        @Size(max = 128) String utmMedium,
        @Size(max = 128) String utmCampaign,
        @Size(max = 128) String utmContent,
        @Size(max = 128) String utmTerm,
        @Size(max = 512) String referrer
) {
    public static AcquisitionSourceDTO empty() {
        return new AcquisitionSourceDTO(null, null, null, null, null, null, null);
    }

    public boolean hasAnyValue() {
        return notBlank(visitorId)
                || notBlank(utmSource)
                || notBlank(utmMedium)
                || notBlank(utmCampaign)
                || notBlank(utmContent)
                || notBlank(utmTerm)
                || notBlank(referrer);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
