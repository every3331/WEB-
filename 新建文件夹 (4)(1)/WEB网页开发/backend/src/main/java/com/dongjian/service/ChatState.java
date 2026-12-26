package com.dongjian.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 学伴请求里的学生状态（issues/evidence）。其余字段（log/probes）不参与后端本地规则。
 */
public class ChatState {

    public record Issue(String nodeId, String errorType, Long at) {
    }

    public record Evidence(int ok, int n) {
        public static final Evidence ZERO = new Evidence(0, 0);
    }

    private final List<Issue> issues;
    private final Map<String, Evidence> evidence;

    public ChatState(List<Issue> issues, Map<String, Evidence> evidence) {
        this.issues = issues == null ? List.of() : List.copyOf(issues);
        this.evidence = evidence == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(evidence));
    }

    public static ChatState empty() {
        return new ChatState(List.of(), Map.of());
    }

    public static ChatState fromJson(JsonNode node) {
        if (node == null || !node.isObject()) {
            return empty();
        }
        List<Issue> issues = new ArrayList<>();
        JsonNode issueNode = node.get("issues");
        if (issueNode != null && issueNode.isArray()) {
            for (JsonNode i : issueNode) {
                if (i == null || !i.isObject()) {
                    continue;
                }
                String nodeId = i.hasNonNull("nodeId") ? i.get("nodeId").asText("") : "";
                String errorType = i.hasNonNull("errorType") ? i.get("errorType").asText("") : "";
                Long at = i.hasNonNull("at") && i.get("at").isNumber() ? i.get("at").asLong() : null;
                issues.add(new Issue(nodeId, errorType, at));
            }
        }
        Map<String, Evidence> evidence = new LinkedHashMap<>();
        JsonNode evNode = node.get("evidence");
        if (evNode != null && evNode.isObject()) {
            evNode.fields().forEachRemaining(e -> {
                JsonNode v = e.getValue();
                if (v != null && v.isObject()) {
                    evidence.put(e.getKey(), new Evidence(safeInt(v.get("ok")), safeInt(v.get("n"))));
                }
            });
        }
        return new ChatState(issues, evidence);
    }

    private static int safeInt(JsonNode n) {
        if (n == null || n.isNull()) {
            return 0;
        }
        if (n.isNumber()) {
            return n.asInt();
        }
        if (n.isTextual()) {
            try {
                return (int) Math.round(Double.parseDouble(n.asText().trim()));
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }

    public List<Issue> issues() {
        return issues;
    }

    public Map<String, Evidence> evidence() {
        return evidence;
    }

    public Evidence evidenceOf(String nodeId) {
        Evidence e = nodeId == null ? null : evidence.get(nodeId);
        return e == null ? Evidence.ZERO : e;
    }
}
