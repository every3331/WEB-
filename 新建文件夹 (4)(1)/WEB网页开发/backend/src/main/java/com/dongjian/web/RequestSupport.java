package com.dongjian.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 控制器公用工具：读取请求体（不依赖 Content-Type，避免字符集歧义）、提取客户端 IP、错误体构造。
 */
final class RequestSupport {

    private RequestSupport() {
    }

    /**
     * 读取请求体并解析为 JSON 对象。非法 JSON 返回 null；合法但非对象返回空对象
     * （与旧版 route.ts 中 body.question 等字段访问行为近似）。
     */
    static ObjectNode readObject(HttpServletRequest request, ObjectMapper mapper) {
        try {
            byte[] bytes = request.getInputStream().readAllBytes();
            if (bytes.length == 0) {
                return null;
            }
            JsonNode node = mapper.readTree(new String(bytes, StandardCharsets.UTF_8));
            if (node == null) {
                return null;
            }
            if (node.isObject()) {
                return (ObjectNode) node;
            }
            return mapper.createObjectNode();
        } catch (IOException e) {
            return null;
        }
    }

    static String clientIp(HttpServletRequest request) {
        String fwd = request.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isEmpty()) {
            String first = fwd.split(",")[0].trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.trim().isEmpty()) {
            return realIp.trim();
        }
        String remote = request.getRemoteAddr();
        return remote == null || remote.isEmpty() ? "local" : remote;
    }

    static Map<String, Object> error(String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", message);
        return out;
    }
}
