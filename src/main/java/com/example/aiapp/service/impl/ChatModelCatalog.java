package com.example.aiapp.service.impl;

import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * AI 对话模型目录，负责将前端模型标识转换为后端路由配置。
 */
public final class ChatModelCatalog {

    private static final Map<String, ModelRoute> ROUTES = Map.ofEntries(
            bailian("qwen3.8-flash"),
            bailian("qwen4-max"),
            bailian("qwen4-35b-a3b"),
            bailian("deepseek-v4.1-flash"),
            bailian("kimi-k3.1-pro"),
            bailian("glm-5.4"),
            bailian("glm-5.3-prime"),
            bailian("kimi-k2.7-code"),
            bailian("qwen3-coder-flash"),
            bailian("qwen3.7-flash"),
            bailian("qwen3.7-plus"),
            bailian("qwen3.8-max"),
            bailian("deepseek-v4-flash"),
            bailian("deepseek-v4-pro"),
            bailian("kimi-k3"),
            Map.entry("gpt-5.5", new ModelRoute("openai", "openai/gpt-5.5")),
            Map.entry("claude-opus-4.6", new ModelRoute("openai", "anthropic/claude-opus-4.6")),
            Map.entry("gemini-3.5-flash", new ModelRoute("openai", "google/gemini-3.5-flash"))
    );

    private static Map.Entry<String, ModelRoute> bailian(String id) {
        return Map.entry(id, new ModelRoute("qwen", id));
    }

    private ChatModelCatalog() {
    }

    public static Map<String, String> apply(String modelId, Map<String, String> baseConfig) {
        Map<String, String> result = new LinkedHashMap<>(baseConfig == null ? Map.of() : baseConfig);
        if (modelId == null || modelId.isBlank()) {
            return Map.copyOf(result);
        }
        ModelRoute route = ROUTES.get(modelId.trim());
        if (route == null) {
            throw new ResponseStatusException(BAD_REQUEST, "不支持的对话模型");
        }
        result.put("CHAT_MODEL_PROVIDER", route.provider());
        result.put("CHAT_MODEL_NAME", route.model());
        return Map.copyOf(result);
    }

    private record ModelRoute(String provider, String model) {
    }
}
