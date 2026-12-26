package com.dongjian.web;

import com.dongjian.service.GuardService;
import com.dongjian.service.VisionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class VisionController {

    private final VisionService visionService;
    private final GuardService guard;
    private final ObjectMapper mapper;

    public VisionController(VisionService visionService, GuardService guard, ObjectMapper mapper) {
        this.visionService = visionService;
        this.guard = guard;
        this.mapper = mapper;
    }

    @PostMapping("/vision")
    public ResponseEntity<Map<String, Object>> vision(HttpServletRequest request) {
        GuardService.Gate gate = guard.allowRequest(RequestSupport.clientIp(request), "vision", 30);
        if (!gate.ok()) {
            return ResponseEntity.status(429)
                    .header("Retry-After", String.valueOf(gate.retryAfterSeconds()))
                    .body(RequestSupport.error("请求有点频繁，稍后再试"));
        }
        ObjectNode body = RequestSupport.readObject(request, mapper);
        if (body == null) {
            return ResponseEntity.badRequest().body(RequestSupport.error("请求体不是合法 JSON"));
        }
        return visionService.vision(body);
    }
}
