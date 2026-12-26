package com.dongjian.web;

import com.dongjian.service.DiagnosisService;
import com.dongjian.service.GuardService;
import com.dongjian.service.ProbeService;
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
public class DiagnoseController {

    private final DiagnosisService diagnosisService;
    private final ProbeService probeService;
    private final GuardService guard;
    private final ObjectMapper mapper;

    public DiagnoseController(DiagnosisService diagnosisService, ProbeService probeService, GuardService guard,
                              ObjectMapper mapper) {
        this.diagnosisService = diagnosisService;
        this.probeService = probeService;
        this.guard = guard;
        this.mapper = mapper;
    }

    @PostMapping("/diagnose")
    public ResponseEntity<Map<String, Object>> diagnose(HttpServletRequest request) {
        long started = System.currentTimeMillis();
        GuardService.Gate gate = guard.allowRequest(RequestSupport.clientIp(request), "diagnose", 60);
        if (!gate.ok()) {
            return ResponseEntity.status(429)
                    .header("Retry-After", String.valueOf(gate.retryAfterSeconds()))
                    .body(RequestSupport.error("请求有点频繁，稍后再试"));
        }
        ObjectNode body = RequestSupport.readObject(request, mapper);
        if (body == null) {
            return ResponseEntity.badRequest().body(RequestSupport.error("请求体不是合法 JSON"));
        }
        return diagnosisService.diagnose(body, started);
    }

    @PostMapping("/probe")
    public ResponseEntity<Map<String, Object>> probe(HttpServletRequest request) {
        long started = System.currentTimeMillis();
        GuardService.Gate gate = guard.allowRequest(RequestSupport.clientIp(request), "probe", 30);
        if (!gate.ok()) {
            return ResponseEntity.status(429)
                    .header("Retry-After", String.valueOf(gate.retryAfterSeconds()))
                    .body(RequestSupport.error("请求有点频繁，稍后再试"));
        }
        ObjectNode body = RequestSupport.readObject(request, mapper);
        if (body == null) {
            return ResponseEntity.badRequest().body(RequestSupport.error("请求体不是合法 JSON"));
        }
        return probeService.generate(body, started);
    }
}
