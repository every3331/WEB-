package com.dongjian.service;

import com.dongjian.knowledge.KnowledgeService;
import com.dongjian.provider.KeyOverrides;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * POST /api/chat 的请求体，解析规则与旧版 route.ts 相同。
 */
public class ChatRequest {

    private final List<ChatMessage> messages;
    private final String question;
    private final String work;
    private final String nodeId;
    private final ChatState state;
    private final String provider;
    private final String model;
    private final Map<String, String> keys;

    private ChatRequest(List<ChatMessage> messages, String question, String work, String nodeId,
                        ChatState state, String provider, String model, Map<String, String> keys) {
        this.messages = messages;
        this.question = question;
        this.work = work;
        this.nodeId = nodeId;
        this.state = state;
        this.provider = provider;
        this.model = model;
        this.keys = keys;
    }

    public static ChatRequest fromJson(ObjectNode body, KnowledgeService knowledge) {
        List<ChatMessage> messages = new ArrayList<>();
        JsonNode mNode = body.get("messages");
        if (mNode != null && mNode.isArray()) {
            for (JsonNode m : mNode) {
                if (m == null || !m.isObject()) {
                    continue;
                }
                String role = m.path("role").asText("");
                JsonNode content = m.get("content");
                if (!("user".equals(role) || "assistant".equals(role)) || content == null || !content.isTextual()) {
                    continue;
                }
                String c = content.asText();
                if (c.length() > 4000) {
                    c = c.substring(0, 4000);
                }
                messages.add(new ChatMessage(role, c));
            }
        }
        if (messages.size() > 12) {
            messages = new ArrayList<>(messages.subList(messages.size() - 12, messages.size()));
        }

        String question = truncate(jsString(body.get("question")).strip(), 2000);
        String work = truncate(jsString(body.get("work")).strip(), 3000);
        String nodeId = null;
        JsonNode nodeNode = body.get("nodeId");
        if (nodeNode != null && nodeNode.isTextual() && knowledge.hasNode(nodeNode.asText())) {
            nodeId = nodeNode.asText();
        }
        ChatState state = ChatState.fromJson(body.get("state"));
        Map<String, String> keys = KeyOverrides.fromJson(body.get("keys"));
        return new ChatRequest(messages, question, work, nodeId, state,
                jsString(body.get("provider")), jsString(body.get("model")), keys);
    }

    private static String jsString(JsonNode v) {
        if (v == null || v.isNull()) {
            return "";
        }
        if (v.isTextual() || v.isNumber() || v.isBoolean()) {
            return v.asText();
        }
        return "";
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    public List<ChatMessage> messages() {
        return messages;
    }

    public String question() {
        return question;
    }

    public String work() {
        return work;
    }

    public String nodeId() {
        return nodeId;
    }

    public ChatState state() {
        return state;
    }

    public String provider() {
        return provider;
    }

    public String model() {
        return model;
    }

    public Map<String, String> keys() {
        return keys;
    }
}
