package com.dongjian.service;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * 学伴 SSE 的内部事件；ChatController 负责映射为契约中的 data JSON。
 */
public record ChatEvent(
        Type type,
        String delta,
        String toolCallId,
        String toolName,
        JsonNode input,
        JsonNode output,
        String errorText
) {

    public enum Type {
        TEXT, TOOL_START, TOOL_INPUT, TOOL_OUTPUT, ERROR, DONE, FATAL
    }

    public static ChatEvent text(String delta) {
        return new ChatEvent(Type.TEXT, delta, null, null, null, null, null);
    }

    public static ChatEvent toolStart(String id, String name) {
        return new ChatEvent(Type.TOOL_START, null, id, name, null, null, null);
    }

    public static ChatEvent toolInput(String id, String name, JsonNode input) {
        return new ChatEvent(Type.TOOL_INPUT, null, id, name, input, null, null);
    }

    public static ChatEvent toolOutput(String id, JsonNode output) {
        return new ChatEvent(Type.TOOL_OUTPUT, null, id, null, null, output, null);
    }

    public static ChatEvent error(String text) {
        return new ChatEvent(Type.ERROR, null, null, null, null, null, text);
    }

    public static ChatEvent done() {
        return new ChatEvent(Type.DONE, null, null, null, null, null, null);
    }

    public static ChatEvent fatal(String text) {
        return new ChatEvent(Type.FATAL, null, null, null, null, null, text);
    }
}
