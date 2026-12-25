package com.example.aiapp.service.impl;

import com.example.aiapp.usage.UsageEventRequest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Rates in microcredits per token. Round only once, after combining all categories. */
record ModelCreditRate(BigDecimal input, BigDecimal output, BigDecimal cacheRead,
                       BigDecimal cacheWrite, long minimum) {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    static long promptTokens(UsageEventRequest event) {
        // Bailian's prompt_tokens already includes cached tokens.
        return Math.max(event.inputTokens(), Math.addExact(event.cacheReadTokens(), event.cacheWriteTokens()));
    }

    long charge(UsageEventRequest event) {
        long uncached = promptTokens(event) - event.cacheReadTokens() - event.cacheWriteTokens();
        BigDecimal total = input.multiply(BigDecimal.valueOf(uncached))
                .add(output.multiply(BigDecimal.valueOf(event.outputTokens())))
                .add(cacheRead.multiply(BigDecimal.valueOf(event.cacheReadTokens())))
                .add(cacheWrite.multiply(BigDecimal.valueOf(event.cacheWriteTokens())));
        if (total.signum() == 0) return 0;
        return Math.max(minimum, total.setScale(0, RoundingMode.CEILING).longValueExact());
    }

    static ModelCreditRate resolve(Map<?, ?> rule, UsageEventRequest event) {
        if (!(rule.get("models") instanceof Map<?, ?> models)) return null;
        for (var entry : models.entrySet()) {
            if (!String.valueOf(entry.getKey()).equalsIgnoreCase(event.model().trim())) continue;
            var model = asMap(entry.getValue());
            ModelCreditRate selected = parse(model);
            long threshold = -1;
            if (model.get("tiers") instanceof List<?> tiers) {
                for (Object raw : tiers) {
                    var tier = asMap(raw);
                    long above = amount(tier.get("above")).longValueExact();
                    if (above > threshold && promptTokens(event) > above) {
                        selected = parse(tier);
                        threshold = above;
                    }
                }
            }
            if (model.get("peak") instanceof Map<?, ?> peak && event.occurredAt() != null) {
                int hour = event.occurredAt().atZoneSameInstant(BUSINESS_ZONE).getHour();
                int start = amount(peak.get("startHour")).intValueExact();
                int end = amount(peak.get("endHour")).intValueExact();
                if (start < end ? hour >= start && hour < end : hour >= start || hour < end) {
                    selected = parse(peak);
                }
            }
            return selected;
        }
        return null;
    }

    static void validateModels(Object rawModels) {
        Set<String> names = new HashSet<>();
        for (var entry : asMap(rawModels).entrySet()) {
            String name = String.valueOf(entry.getKey());
            if (name.isBlank() || !name.equals(name.trim()) || !names.add(name.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("Invalid model name");
            }
            var model = asMap(entry.getValue());
            parse(model);
            if (model.containsKey("tiers")) {
                if (!(model.get("tiers") instanceof List<?> tiers)) throw new IllegalArgumentException("Invalid tiers");
                Set<Long> thresholds = new HashSet<>();
                for (Object raw : tiers) {
                    var tier = asMap(raw);
                    if (!thresholds.add(amount(tier.get("above")).longValueExact())) {
                        throw new IllegalArgumentException("Duplicate tier");
                    }
                    parse(tier);
                }
            }
            if (model.containsKey("peak")) {
                var peak = asMap(model.get("peak"));
                int start = amount(peak.get("startHour")).intValueExact();
                int end = amount(peak.get("endHour")).intValueExact();
                if (start >= 24 || end > 24 || start == end) throw new IllegalArgumentException("Invalid peak");
                parse(peak);
            }
        }
    }

    private static ModelCreditRate parse(Map<?, ?> row) {
        BigDecimal input = amount(row.get("input"));
        BigDecimal output = amount(row.get("output"));
        if (input.signum() == 0 || output.signum() == 0) throw new IllegalArgumentException("Invalid token price");
        return new ModelCreditRate(input, output,
                row.containsKey("cacheRead") ? amount(row.get("cacheRead")) : input,
                row.containsKey("cacheWrite") ? amount(row.get("cacheWrite")) : input,
                row.containsKey("minimum") ? amount(row.get("minimum")).longValueExact() : 0);
    }

    private static Map<?, ?> asMap(Object raw) {
        if (raw instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException("Invalid model rate");
    }

    private static BigDecimal amount(Object raw) {
        BigDecimal value = new BigDecimal(String.valueOf(raw));
        if (value.signum() < 0 || value.scale() > 12 || value.compareTo(BigDecimal.valueOf(1_000_000_000L)) > 0) {
            throw new IllegalArgumentException("Invalid rate amount");
        }
        return value;
    }
}
