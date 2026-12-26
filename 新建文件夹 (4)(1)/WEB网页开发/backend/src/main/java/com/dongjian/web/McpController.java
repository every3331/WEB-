package com.dongjian.web;

import com.dongjian.service.ChatState;
import com.dongjian.service.GuardService;
import com.dongjian.service.KnowledgeToolService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCP Streamable HTTP 只读适配层（JSON-RPC 2.0，无状态 JSON 响应）：
 * POST /mcp
 * - initialize
 * - notifications/initialized（202）
 * - ping
 * - tools/list
 * - tools/call（recall_nodes / get_node / get_practice / build_plan）
 *
 * 说明：
 * - 工具 schema 与 ChatService 的 Function Calling 共用 KnowledgeToolService；
 * - 只暴露 4 个无状态知识工具；依赖学生个人证据的 get_evidence 只在站内 Agent 使用，不通过 MCP 暴露；
 * - 所有工具只读，不写档案；本适配层不实现 resources / prompts / sampling；
 * - GET /mcp 返回 405（不提供服务器主动推送的 SSE 流）。
 */
@RestController
@RequestMapping("/mcp")
public class McpController {

    private static final String SERVER_NAME = "dongjian-knowledge-mcp";
    private static final String SERVER_VERSION = "1.0.0";
    private static final String DEFAULT_PROTOCOL = "2025-06-18";
    private static final List<String> SUPPORTED_PROTOCOLS = List.of(
            "2025-11-25", "2025-06-18", "2025-03-26", "2024-11-05"
    );
    private static final String INSTRUCTIONS =
            "洞见·学情诊断所只读知识工具。可用 recall_nodes 召回候选、get_node 查知识点、get_practice 取练习题、build_plan 生成补课链。所有工具只读，不修改学生档案。";

    private final KnowledgeToolService toolbox;
    private final GuardService guard;
    private final ObjectMapper mapper;

    public McpController(KnowledgeToolService toolbox, GuardService guard, ObjectMapper mapper) {
        this.toolbox = toolbox;
        this.guard = guard;
        this.mapper = mapper;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> get() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jsonrpc", "2.0");
        body.put("id", null);
        body.put("error", Map.of("code", -32000, "message", "GET not supported; use POST /mcp (stateless JSON response, no SSE stream)"));
        return ResponseEntity.status(405)
                .header("Allow", "POST")
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> post(HttpServletRequest request) {
        GuardService.Gate gate = guard.allowRequest(RequestSupport.clientIp(request), "mcp", 600);
        if (!gate.ok()) {
            return ResponseEntity.status(429)
                    .header("Retry-After", String.valueOf(gate.retryAfterSeconds()))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(rpcError(null, -32000, "Rate limit exceeded; retry later"));
        }

        ObjectNode body = RequestSupport.readObject(request, mapper);
        if (body == null) {
            return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON)
                    .body(rpcError(null, -32700, "Parse error: request body is not valid JSON"));
        }

        JsonNode id = body.get("id");
        boolean notification = id == null || id.isNull();
        String method = body.path("method").asText("");
        if (!"2.0".equals(body.path("jsonrpc").asText()) || method.isEmpty()) {
            if (notification) {
                return ResponseEntity.accepted().build();
            }
            return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON)
                    .body(rpcError(id, -32600, "Invalid Request: jsonrpc must be 2.0 and method is required"));
        }

        JsonNode params = body.path("params");
        try {
            Object result;
            switch (method) {
                case "initialize" -> result = initialize(params);
                case "ping" -> result = Map.of();
                case "tools/list" -> result = toolsList();
                case "tools/call" -> result = toolsCall(params);
                case "notifications/initialized" -> {
                    return ResponseEntity.accepted().build();
                }
                default -> {
                    if (notification) {
                        return ResponseEntity.accepted().build();
                    }
                    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                            .body(rpcError(id, -32601, "Method not found: " + method));
                }
            }
            if (notification) {
                return ResponseEntity.accepted().build();
            }
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("jsonrpc", "2.0");
            response.put("id", id);
            response.put("result", result);
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(response);
        } catch (ToolCallException e) {
            if (notification) {
                return ResponseEntity.accepted().build();
            }
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON)
                    .body(rpcError(id, e.code, e.getMessage()));
        }
    }

    private Map<String, Object> initialize(JsonNode params) {
        String requested = params.path("protocolVersion").asText("");
        String protocol = SUPPORTED_PROTOCOLS.contains(requested) ? requested : DEFAULT_PROTOCOL;
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", protocol);
        result.put("capabilities", Map.of("tools", Map.of("listChanged", false)));
        Map<String, Object> serverInfo = new LinkedHashMap<>();
        serverInfo.put("name", SERVER_NAME);
        serverInfo.put("version", SERVER_VERSION);
        result.put("serverInfo", serverInfo);
        result.put("instructions", INSTRUCTIONS);
        return result;
    }

    private Map<String, Object> toolsList() {
        ArrayNode tools = toolbox.mcpTools();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("tools", tools);
        return result;
    }

    private Map<String, Object> toolsCall(JsonNode params) {
        String name = params.path("name").asText("");
        if (name.isEmpty()) {
            throw new ToolCallException(-32602, "Invalid params: tools/call requires name");
        }
        if (!toolbox.supportsMcp(name)) {
            throw new ToolCallException(-32602, "Unknown or non-exposed tool: " + name);
        }
        JsonNode arguments = params.get("arguments");
        JsonNode args = arguments != null && arguments.isObject() ? arguments : mapper.createObjectNode();
        JsonNode output = toolbox.execute(name, args, ChatState.empty());

        boolean isError = isErrorNode(output);
        String text;
        try {
            text = mapper.writeValueAsString(output);
        } catch (Exception e) {
            text = "{\"error\":\"serialize_failed\"}";
            isError = true;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", List.of(Map.of("type", "text", "text", text)));
        // MCP 2025-06-18 的 structuredContent 必须是 object；数组结果包一层 items/count。
        if (output != null && output.isObject()) {
            result.put("structuredContent", output);
        } else if (output != null && output.isArray()) {
            Map<String, Object> wrapped = new LinkedHashMap<>();
            wrapped.put("items", output);
            wrapped.put("count", output.size());
            result.put("structuredContent", wrapped);
        }
        result.put("isError", isError);
        return result;
    }

    private boolean isErrorNode(JsonNode node) {
        return node != null && node.isObject() && (node.has("error") || node.has("isError"));
    }

    private Map<String, Object> rpcError(JsonNode id, int code, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("code", code);
        error.put("message", message);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jsonrpc", "2.0");
        out.put("id", id == null || id.isNull() ? null : mapper.convertValue(id, Object.class));
        out.put("error", error);
        return out;
    }

    private static final class ToolCallException extends RuntimeException {
        private final int code;

        private ToolCallException(int code, String message) {
            super(message);
            this.code = code;
        }
    }
}
