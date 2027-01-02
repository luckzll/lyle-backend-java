package com.example.aiapp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 下载统计与内部测试账号排除配置。名单只接受用户名或用户 ID，不包含密码或密钥。
 */
@ConfigurationProperties(prefix = "app.experience")
public record ExperienceAnalyticsProperties(
        String excludedUsernames,
        String excludedUserIds
) {
    public ExperienceAnalyticsProperties {
        excludedUsernames = excludedUsernames == null ? "" : excludedUsernames;
        excludedUserIds = excludedUserIds == null ? "" : excludedUserIds;
    }
}
