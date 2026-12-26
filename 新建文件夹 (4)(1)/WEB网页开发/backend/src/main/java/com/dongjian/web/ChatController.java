package com.dongjian.web;

import com.dongjian.knowledge.KnowledgeService;
import com.dongjian.service.ChatEvent;
import com.dongjian.service.ChatOutcome;
import com.dongjian.service.ChatRequest;
import com.dongjian.service.ChatService;
import com.dongjian.service.ChatStream;
import com.dongjian.service.GuardService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * POST /api/chat → text/event-stream。
 * 事件名与旧 AI SDK UIMessage 流保持一致；本地引擎与模型共用同一套写出逻辑。
 *
 * 采用同步写出而不是 ResponseEntity<StreamingResponseBody>：
 * 同一个接口既可能返回 JSON 错误（400/429）又可能返回 SSE；同步写法可以在
 * prepare() 完成并确定 source 之后再设置响应头，避免首事件前失败时头已提交。
 */
@RestController
@RequestMapping("/api")
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);
    private static final long EVENT_TIMEOUT_MS = 60_000L;

    private final ChatService chatService;
    private final GuardService guard;
    private final KnowledgeService knowledge;
    private final ObjectMapper mapper;

    public ChatController(ChatService chatService, GuardService guard, KnowledgeService knowledge,
                          ObjectMapper mapper) {
        this.chatService = chatService;
        this.guard = guard;
        this.knowledge = knowledge;
        this.mapper = mapper;
    }

    @PostMapping("/chat")
    public void chat(HttpServletRequest request, HttpServletResponse response) throws IOException {
        GuardService.Gate gate = guard.allowRequest(RequestSupport.clientIp(request), "chat", 120);
        if (!gate.ok()) {
            writeJson(response, 429, RequestSupport.error("请求有点频繁，稍后再试"), gate.retryAfterSeconds());
            return;
        }
        ObjectNode body = RequestSupport.readObject(request, mapper);
        if (body == null) {
            writeJson(response, 400, RequestSupport.error("请求体不是合法 JSON"), null);
            return;
        }

        ChatRequest chatRequest = ChatRequest.fromJson(body, knowledge);
        ChatOutcome outcome;
        try {
            outcome = chatService.prepare(chatRequest);
        } catch (RuntimeException e) {
            log.warn("[chat] prepare failed reason={}", truncate(e.getMessage(), 200));
            writeJson(response, 500, RequestSupport.error("服务暂时不可用，请稍后再试"), null);
            return;
        }

        response.setStatus(200);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("text/event-stream; charset=utf-8");
        response.setHeader("Cache-Control", "no-cache");

        if (!outcome.isModel()) {
            response.setHeader("x-dj-source", "local-engine");
            if (outcome.fallback() != null) {
                response.setHeader("x-dj-fallback", outcome.fallback());
            }
            try {
                writeLocal(response.getOutputStream(), outcome.localText());
            } catch (IOException e) {
                log.debug("[chat] client disconnected during local stream");
            }
            return;
        }

        response.setHeader("x-dj-source", "model");
        response.setHeader("x-dj-provider", outcome.provider());
        response.setHeader("x-dj-model", outcome.modelId());
        ChatStream stream = outcome.stream();
        try {
            writeModel(response.getOutputStream(), stream);
        } catch (IOException e) {
            stream.cancel();
            log.debug("[chat] client disconnected during model stream");
        }
    }

    private void writeJson(HttpServletResponse response, int status, Map<String, Object> body,
                           Long retryAfterSeconds) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json; charset=utf-8");
        if (retryAfterSeconds != null) {
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        }
        mapper.writeValue(response.getOutputStream(), body);
        response.getOutputStream().flush();
    }

    private void writeLocal(OutputStream out, String text) throws IOException {
        for (String chunk : ChatService.chunks(text, 24)) {
            writeText(out, "local", chunk);
        }
        writeFinish(out);
        writeDone(out);
    }

    private void writeModel(OutputStream out, ChatStream stream) throws IOException {
        try {
            ChatEvent first = stream.first();
            boolean done = first != null && handle(first, out);
            while (!done) {
                ChatEvent next = stream.next(EVENT_TIMEOUT_MS);
                if (next == null) {
                    writeError(out, "模型响应超时");
                    break;
                }
                done = handle(next, out);
            }
            writeFinish(out);
            writeDone(out);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stream.cancel();
            try {
                writeError(out, "模型响应被中断");
                writeFinish(out);
                writeDone(out);
            } catch (IOException ignored) {
                // client already gone
            }
        } catch (IOException e) {
            stream.cancel();
            throw e;
        }
    }

    /** 处理一个模型事件；返回是否为 DONE。 */
    private boolean handle(ChatEvent event, OutputStream out) throws IOException {
        switch (event.type()) {
            case TEXT -> writeText(out, "txt", event.delta());
            case TOOL_START -> {
                ObjectNode e = mapper.createObjectNode();
                e.put("type", "tool-input-start");
                e.put("toolCallId", event.toolCallId());
                e.put("toolName", event.toolName());
                writeSse(out, e);
            }
            case TOOL_INPUT -> {
                ObjectNode e = mapper.createObjectNode();
                e.put("type", "tool-input-available");
                e.put("toolCallId", event.toolCallId());
                e.put("toolName", event.toolName());
                if (event.input() == null) {
                    e.putObject("input");
                } else {
                    e.set("input", event.input());
                }
                writeSse(out, e);
            }
            case TOOL_OUTPUT -> {
                ObjectNode e = mapper.createObjectNode();
                e.put("type", "tool-output-available");
                e.put("toolCallId", event.toolCallId());
                if (event.output() == null) {
                    e.putObject("output");
                } else {
                    e.set("output", event.output());
                }
                writeSse(out, e);
            }
            case ERROR -> writeError(out, event.errorText());
            case FATAL -> writeError(out, event.errorText());
            case DONE -> {
                return true;
            }
            default -> {
                // ignore
            }
        }
        return false;
    }

    private void writeText(OutputStream out, String id, String delta) throws IOException {
        ObjectNode e = mapper.createObjectNode();
        e.put("type", "text-delta");
        e.put("id", id);
        e.put("delta", delta == null ? "" : delta);
        writeSse(out, e);
    }

    private void writeError(OutputStream out, String errorText) throws IOException {
        ObjectNode e = mapper.createObjectNode();
        e.put("type", "error");
        e.put("errorText", errorText == null ? "" : errorText);
        writeSse(out, e);
    }

    private void writeFinish(OutputStream out) throws IOException {
        ObjectNode e = mapper.createObjectNode();
        e.put("type", "finish");
        writeSse(out, e);
    }

    private void writeDone(OutputStream out) throws IOException {
        out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private void writeSse(OutputStream out, ObjectNode data) throws IOException {
        byte[] bytes = ("data: " + mapper.writeValueAsString(data) + "\n\n").getBytes(StandardCharsets.UTF_8);
        out.write(bytes);
        out.flush();
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }
}
