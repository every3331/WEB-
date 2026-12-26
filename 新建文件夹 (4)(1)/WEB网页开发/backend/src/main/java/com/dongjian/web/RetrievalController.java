package com.dongjian.web;

import com.dongjian.knowledge.RetrievalService;
import com.dongjian.service.GuardService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * GET/POST /api/retrieve：把 Graph-RAG 检索过程单独暴露出来，方便评测、演示和外部复用。
 * 请求：{"question":"题干或关键词","work":"可选学生写法","limit":10}
 */
@RestController
@RequestMapping("/api")
public class RetrievalController {

    private final RetrievalService retrieval;
    private final GuardService guard;
    private final ObjectMapper mapper;

    public RetrievalController(RetrievalService retrieval, GuardService guard, ObjectMapper mapper) {
        this.retrieval = retrieval;
        this.guard = guard;
        this.mapper = mapper;
    }

    @PostMapping("/retrieve")
    public ResponseEntity<Map<String, Object>> retrieve(HttpServletRequest request) {
        GuardService.Gate gate = guard.allowRequest(RequestSupport.clientIp(request), "retrieve", 120);
        if (!gate.ok()) {
            return ResponseEntity.status(429)
                    .header("Retry-After", String.valueOf(gate.retryAfterSeconds()))
                    .body(RequestSupport.error("请求有点频繁，稍后再试"));
        }
        ObjectNode body = RequestSupport.readObject(request, mapper);
        if (body == null) {
            return ResponseEntity.badRequest().body(RequestSupport.error("请求体不是合法 JSON"));
        }
        String question = body.path("question").asText("").strip();
        String work = body.path("work").asText("").strip();
        if (question.length() < 2) {
            return ResponseEntity.badRequest().body(RequestSupport.error("question 太短，至少 2 个字"));
        }
        int limit = body.path("limit").isNumber() ? body.path("limit").asInt() : 10;
        limit = Math.min(20, Math.max(1, limit));
        String text = question + "\n" + work;
        RetrievalService.Trace trace = retrieval.retrieve(text, limit);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("query", question);
        out.put("retrieval", trace);
        return ResponseEntity.ok(out);
    }
}
