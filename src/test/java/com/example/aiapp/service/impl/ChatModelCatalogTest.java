package com.example.aiapp.service.impl;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChatModelCatalogTest {

    @Test
    void appliesEverySupportedPublicModelIdWithoutDroppingBaseConfig() {
        Map<String, String> base = Map.of("REVIEWER_ENABLED", "true");

        assertRoute("qwen3.8-flash", "qwen", "qwen3.8-flash", base);
        assertRoute("qwen4-max", "qwen", "qwen4-max", base);
        assertRoute("qwen4-35b-a3b", "qwen", "qwen4-35b-a3b", base);
        assertRoute("deepseek-v4.1-flash", "qwen", "deepseek-v4.1-flash", base);
        assertRoute("kimi-k3.1-pro", "qwen", "kimi-k3.1-pro", base);
        assertRoute("glm-5.4", "qwen", "glm-5.4", base);
        assertRoute("glm-5.3-prime", "qwen", "glm-5.3-prime", base);
        assertRoute("kimi-k2.7-code", "qwen", "kimi-k2.7-code", base);
        assertRoute("qwen3-coder-flash", "qwen", "qwen3-coder-flash", base);
        assertRoute("qwen3.7-flash", "qwen", "qwen3.7-flash", base);
        assertRoute("gpt-5.5", "openai", "openai/gpt-5.5", base);
        assertRoute("claude-opus-4.6", "openai", "anthropic/claude-opus-4.6", base);
        assertRoute("gemini-3.5-flash", "openai", "google/gemini-3.5-flash", base);
        assertRoute("qwen3.7-plus", "qwen", "qwen3.7-plus", base);
        assertRoute("qwen3.8-max", "qwen", "qwen3.8-max", base);
        assertRoute("deepseek-v4-flash", "qwen", "deepseek-v4-flash", base);
        assertRoute("deepseek-v4-pro", "qwen", "deepseek-v4-pro", base);
        assertRoute("kimi-k3", "qwen", "kimi-k3", base);
    }

    @Test
    void rejectsArbitraryClientSuppliedModels() {
        assertThatThrownBy(() -> ChatModelCatalog.apply("attacker/model", Map.of()))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("不支持的对话模型");
    }

    @Test
    void keepsConfiguredDefaultForOlderClients() {
        Map<String, String> base = Map.of("REVIEWER_ENABLED", "true");
        assertThat(ChatModelCatalog.apply(null, base)).isEqualTo(base);
    }

    private void assertRoute(
            String modelId,
            String provider,
            String model,
            Map<String, String> base
    ) {
        Map<String, String> result = ChatModelCatalog.apply(modelId, base);
        assertThat(result)
                .containsEntry("REVIEWER_ENABLED", "true")
                .containsEntry("CHAT_MODEL_PROVIDER", provider)
                .containsEntry("CHAT_MODEL_NAME", model);
    }
}
