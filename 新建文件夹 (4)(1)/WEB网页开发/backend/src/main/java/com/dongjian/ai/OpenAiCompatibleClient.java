package com.dongjian.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * 通用 OpenAI 兼容 /chat/completions 客户端：
 * - 非流式 JSON 调用（诊断 / 视觉）；
 * - 流式 SSE 调用（学伴），解析 content delta 与 tool_calls 增量；
 * - 智谱 thinking 注入的便捷方法（调用方按旧版规则决定何时注入）。
 */
@Component
public class OpenAiCompatibleClient {

    private static final Pattern ZHIPU_THINKING_MODEL = Pattern.compile("^glm-4\\.(5|6|7)", Pattern.CASE_INSENSITIVE);

    private final ObjectMapper mapper;
    private final HttpClient http;

    public OpenAiCompatibleClient(ObjectMapper mapper) {
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    public static boolean zhipuThinkingModel(String model) {
        return model != null && ZHIPU_THINKING_MODEL.matcher(model).find();
    }

    /**
     * 对齐旧版 AI SDK 的 OpenAI o 系列能力：
     * system 消息用 developer 角色、去掉 temperature、max_tokens → max_completion_tokens。
     */
    public static boolean isOpenAiReasoningModel(String providerId, String modelId) {
        return "openai".equals(providerId) && modelId != null && modelId.matches("^o\\d.*");
    }

    /** 旧版 zhipuFetch 的等价逻辑：glm-4.5/4.6/4.7 且未显式设置 thinking 时注入 disabled/enabled。 */
    public static void injectZhipuThinking(ObjectNode body, String model, boolean enabled) {
        if (!zhipuThinkingModel(model)) {
            return;
        }
        JsonNode thinking = body.get("thinking");
        boolean truthy = thinking != null
                && !thinking.isNull()
                && !(thinking.isBoolean() && !thinking.asBoolean())
                && !(thinking.isTextual() && thinking.asText().isEmpty());
        if (!truthy) {
            ObjectNode t = body.putObject("thinking");
            t.put("type", enabled ? "enabled" : "disabled");
        }
    }

    private URI chatCompletionsUri(String baseURL) {
        String base = baseURL == null ? "" : baseURL.replaceAll("/+$", "");
        return URI.create(base + "/chat/completions");
    }

    private HttpRequest.Builder requestBuilder(String baseURL, String apiKey, String accept) {
        return HttpRequest.newBuilder()
                .uri(chatCompletionsUri(baseURL))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", accept);
    }

    /** 非流式 chat completion，返回 choices[0].message.content 文本。 */
    public String complete(String baseURL, String apiKey, ObjectNode body, Duration timeout) {
        String payload;
        try {
            payload = mapper.writeValueAsString(body);
        } catch (IOException e) {
            throw new ModelCallException("请求序列化失败", e);
        }
        HttpResponse<String> response;
        try {
            HttpRequest request = requestBuilder(baseURL, apiKey, "application/json")
                    .timeout(timeout)
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ModelCallException("请求失败: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelCallException("请求被中断", e);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new ModelCallException(describeError(response.statusCode(), response.body()));
        }
        return extractMessageContent(response.body());
    }

    /** 从 chat completion JSON 中提取 choices[0].message.content。 */
    public String extractMessageContent(String responseBody) {
        try {
            JsonNode root = mapper.readTree(responseBody);
            if (root == null) {
                return "";
            }
            JsonNode error = root.get("error");
            if (error != null && !error.isNull()) {
                throw new ModelCallException(errorMessage(error));
            }
            JsonNode message = root.path("choices").path(0).path("message");
            return contentText(message.get("content"));
        } catch (ModelCallException e) {
            throw e;
        } catch (Exception e) {
            throw new ModelCallException("响应不是合法 JSON", e);
        }
    }

    private static String contentText(JsonNode content) {
        if (content == null || content.isNull()) {
            return "";
        }
        if (content.isTextual()) {
            return content.asText();
        }
        if (content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : content) {
                if (part.isTextual()) {
                    sb.append(part.asText());
                } else if (part.isObject() && part.has("text") && part.get("text").isTextual()) {
                    sb.append(part.get("text").asText());
                }
            }
            return sb.toString();
        }
        return content.asText("");
    }

    private static String errorMessage(JsonNode error) {
        if (error == null || error.isNull()) {
            return "upstream error";
        }
        if (error.isTextual()) {
            return error.asText();
        }
        JsonNode msg = error.get("message");
        if (msg != null && msg.isTextual()) {
            return msg.asText();
        }
        return error.toString();
    }

    private static String describeError(int status, String body) {
        String b = body == null ? "" : body.trim();
        if (b.length() > 300) {
            b = b.substring(0, 300);
        }
        return "HTTP " + status + (b.isEmpty() ? "" : " " + b);
    }

    /**
     * 流式 chat completion。content delta 通过 onDelta 实时回调；
     * 同时累积 tool_calls 增量，结束时返回完整 content 与 tool_calls。
     */
    public StreamStepResult streamChat(String baseURL, String apiKey, ObjectNode body, Duration timeout,
                                       StreamControl control, Consumer<String> onDelta) {
        String payload;
        try {
            payload = mapper.writeValueAsString(body);
        } catch (IOException e) {
            throw new ModelCallException("请求序列化失败", e);
        }
        HttpResponse<InputStream> response;
        try {
            HttpRequest request = requestBuilder(baseURL, apiKey, "text/event-stream")
                    .timeout(timeout)
                    .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                    .build();
            response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (IOException e) {
            throw new ModelCallException("请求失败: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ModelCallException("请求被中断", e);
        }

        InputStream stream = response.body();
        if (control != null) {
            control.attach(stream);
        }
        try {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String errBody = readAll(stream);
                throw new ModelCallException(describeError(response.statusCode(), errBody));
            }
            String contentType = response.headers().firstValue("content-type").orElse("");
            if (contentType.toLowerCase().contains("text/event-stream")) {
                return parseSse(stream, onDelta, control);
            }
            // 某些网关忽略 stream=true，直接返回完整 JSON；按一次性结果处理。
            String raw = readAll(stream);
            return parseFullCompletion(raw, onDelta);
        } finally {
            if (control != null) {
                control.detach(stream);
            }
            try {
                stream.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
    }

    private static String readAll(InputStream stream) {
        try {
            byte[] bytes = stream.readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ModelCallException("读取响应失败: " + e.getMessage(), e);
        }
    }

    private StreamStepResult parseFullCompletion(String raw, Consumer<String> onDelta) {
        StreamStepResult result;
        try {
            JsonNode root = mapper.readTree(raw);
            JsonNode error = root == null ? null : root.get("error");
            if (error != null && !error.isNull()) {
                throw new ModelCallException(errorMessage(error));
            }
            JsonNode choice = root == null ? null : root.path("choices").path(0);
            JsonNode message = choice == null ? null : choice.path("message");
            String content = contentText(message == null ? null : message.get("content"));
            if (!content.isEmpty() && onDelta != null) {
                onDelta.accept(content);
            }
            List<ToolCall> calls = new ArrayList<>();
            if (message != null && message.has("tool_calls") && message.get("tool_calls").isArray()) {
                for (JsonNode tc : message.get("tool_calls")) {
                    JsonNode fn = tc.get("function");
                    calls.add(new ToolCall(
                            tc.path("id").asText(""),
                            fn != null ? fn.path("name").asText("") : "",
                            fn != null ? fn.path("arguments").asText("") : ""));
                }
            }
            String finish = choice == null ? "" : choice.path("finish_reason").asText("");
            result = new StreamStepResult(content, calls, finish);
        } catch (ModelCallException e) {
            throw e;
        } catch (Exception e) {
            throw new ModelCallException("响应不是合法 JSON", e);
        }
        return result;
    }

    private static final class ToolCallBuilder {
        String id = "";
        String name = "";
        final StringBuilder arguments = new StringBuilder();
    }

    private StreamStepResult parseSse(InputStream stream, Consumer<String> onDelta, StreamControl control) {
        StringBuilder content = new StringBuilder();
        Map<Integer, ToolCallBuilder> calls = new TreeMap<>();
        String finishReason = "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (control != null && control.isCancelled()) {
                    throw new ModelCallException("cancelled");
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                    continue;
                }
                if (!trimmed.startsWith("data:")) {
                    continue;
                }
                String data = trimmed.substring(5).trim();
                if (data.isEmpty()) {
                    continue;
                }
                if ("[DONE]".equals(data)) {
                    break;
                }
                JsonNode chunk;
                try {
                    chunk = mapper.readTree(data);
                } catch (Exception e) {
                    // 某些网关会夹带非 JSON 心跳；忽略，尝试后续事件。
                    continue;
                }
                if (chunk == null) {
                    continue;
                }
                JsonNode error = chunk.get("error");
                if (error != null && !error.isNull()) {
                    throw new ModelCallException(errorMessage(error));
                }
                JsonNode choices = chunk.get("choices");
                if (choices == null || !choices.isArray()) {
                    continue;
                }
                for (JsonNode choice : choices) {
                    JsonNode delta = choice.get("delta");
                    if (delta != null && delta.isObject()) {
                        String c = contentText(delta.get("content"));
                        if (!c.isEmpty()) {
                            content.append(c);
                            if (onDelta != null) {
                                onDelta.accept(c);
                            }
                        }
                        JsonNode toolCalls = delta.get("tool_calls");
                        if (toolCalls != null && toolCalls.isArray()) {
                            for (int i = 0; i < toolCalls.size(); i++) {
                                JsonNode tc = toolCalls.get(i);
                                int index = tc.hasNonNull("index") && tc.get("index").isNumber()
                                        ? tc.get("index").asInt() : i;
                                ToolCallBuilder b = calls.computeIfAbsent(index, k -> new ToolCallBuilder());
                                if (tc.hasNonNull("id") && tc.get("id").isTextual() && !tc.get("id").asText().isEmpty()) {
                                    b.id = tc.get("id").asText();
                                }
                                JsonNode fn = tc.get("function");
                                if (fn != null && fn.isObject()) {
                                    if (fn.hasNonNull("name") && fn.get("name").isTextual()) {
                                        String namePart = fn.get("name").asText();
                                        if (!namePart.isEmpty()) {
                                            // 名称通常一次给全；若被拆分则拼接。
                                            if (b.name.isEmpty() || b.name.equals(namePart)) {
                                                b.name = namePart;
                                            } else if (!b.name.endsWith(namePart)) {
                                                b.name += namePart;
                                            }
                                        }
                                    }
                                    if (fn.has("arguments")) {
                                        JsonNode args = fn.get("arguments");
                                        if (args.isTextual()) {
                                            b.arguments.append(args.asText());
                                        } else if (args.isObject()) {
                                            b.arguments.append(args.toString());
                                        }
                                    }
                                }
                            }
                        }
                    }
                    JsonNode fr = choice.get("finish_reason");
                    if (fr != null && fr.isTextual() && !fr.asText().isEmpty()) {
                        finishReason = fr.asText();
                    }
                }
            }
        } catch (ModelCallException e) {
            throw e;
        } catch (IOException e) {
            if (control != null && control.isCancelled()) {
                throw new ModelCallException("cancelled", e);
            }
            throw new ModelCallException("读取流失败: " + e.getMessage(), e);
        }

        List<ToolCall> out = new ArrayList<>();
        for (ToolCallBuilder b : calls.values()) {
            out.add(new ToolCall(b.id, b.name, b.arguments.toString()));
        }
        return new StreamStepResult(content.toString(), out, finishReason);
    }

    /** 便于生成 OpenAI tools 的 JSON schema 节点。 */
    public Map<String, Object> toolFunction(String name, String description, Map<String, Object> parameters) {
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", name);
        fn.put("description", description);
        fn.put("parameters", parameters);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", fn);
        return tool;
    }

    public ObjectNode newRequestBody(String model, boolean stream) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", model);
        if (stream) {
            body.put("stream", true);
        }
        return body;
    }
}
