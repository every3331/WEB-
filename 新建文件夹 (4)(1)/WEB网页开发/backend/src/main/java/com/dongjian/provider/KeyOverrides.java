package com.dongjian.provider;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 浏览器端 BYOK：{ providerId: apiKey }。
 * 只在单次请求的内存中使用，不写日志、不落盘、不缓存。
 */
public final class KeyOverrides {

    private KeyOverrides() {
    }

    public static Map<String, String> fromJson(JsonNode node) {
        if (node == null || !node.isObject()) {
            return Collections.emptyMap();
        }
        Map<String, String> out = new LinkedHashMap<>();
        node.fields().forEachRemaining(e -> {
            if (e.getValue() != null && e.getValue().isTextual()) {
                String value = e.getValue().asText();
                if (!value.isEmpty()) {
                    out.put(e.getKey(), value);
                }
            }
        });
        return out;
    }

    public static Map<String, String> empty() {
        return Collections.emptyMap();
    }
}
