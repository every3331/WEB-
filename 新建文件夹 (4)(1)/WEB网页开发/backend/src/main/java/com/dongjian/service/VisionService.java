package com.dongjian.service;

import com.dongjian.ai.OpenAiCompatibleClient;
import com.dongjian.provider.KeyOverrides;
import com.dongjian.provider.ProviderRegistry;
import com.dongjian.provider.VisionEndpoint;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * POST /api/vision：视觉读题。
 * 对应旧版 web/app/api/vision/route.ts：
 * - 智谱使用 raw base64（不带 data URL），其它 OpenAI 兼容网关使用 data URL；
 * - 智谱始终带 thinking 控制；response_format 失败时自动降级重试一次；
 * - 视觉链内自动尝试同 Provider 的其它视觉模型（4.6V → 4.1V-Thinking）；
 * - 解析时剥离 <think> 与 <answer> 标签后再提取 JSON。
 */
@Service
public class VisionService {

    private static final Logger log = LoggerFactory.getLogger(VisionService.class);
    private static final Pattern IMAGE_DATA_URL = Pattern.compile("^data:image/(png|jpe?g|webp|gif);base64,");
    private static final Pattern ZHIPU_PREFIX = Pattern.compile("^data:image/[^;]+;base64,");
    private static final Pattern THINK_BLOCK = Pattern.compile("<think>[\\s\\S]*?</think>", Pattern.CASE_INSENSITIVE);
    private static final Pattern THINK_ANSWER_TAG = Pattern.compile("</?(?:think|answer)>", Pattern.CASE_INSENSITIVE);
    private static final String SYSTEM_PROMPT = "你是数学题识别助手。读图片，分别抄出「题目」与「学生自己的写法」。手写公式用常见的线性写法（如 lim(x→0) sin(x)/x、f′(x)、∫）。看不清的地方写「[看不清]」不要猜。只输出 JSON：{\"question\":\"...\",\"work\":\"...\"}";

    private final ProviderRegistry providers;
    private final BudgetService budget;
    private final OpenAiCompatibleClient client;
    private final ObjectMapper mapper;

    public VisionService(ProviderRegistry providers, BudgetService budget, OpenAiCompatibleClient client,
                         ObjectMapper mapper) {
        this.providers = providers;
        this.budget = budget;
        this.client = client;
        this.mapper = mapper;
    }

    public ResponseEntity<Map<String, Object>> vision(ObjectNode body) {
        String image = jsString(body.get("image"));
        if (!IMAGE_DATA_URL.matcher(image).find()) {
            return error(400, "请上传 PNG/JPG/WebP 图片", null, null, false);
        }
        if (image.length() > 8 * 1024 * 1024) {
            return error(413, "图片过大（压缩到 8MB 以内）", null, null, false);
        }
        if (!budget.canUseModel()) {
            return error(429, "今日模型调用额度已用完，明天再试或直接粘贴文字。", null, null, false);
        }

        String provider = jsString(body.get("provider"));
        String model = jsString(body.get("model"));
        Map<String, String> keys = KeyOverrides.fromJson(body.get("keys"));
        List<VisionEndpoint> chain = providers.visionEndpointChain(
                provider.isEmpty() ? null : provider,
                model.isEmpty() ? null : model,
                keys);
        if (chain.isEmpty()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("error", "no_vision_model");
            out.put("hint", "配置带视觉能力的模型（如 glm-4.6v-flash / qwen-vl-max / gpt-4o）后再试；也可以直接粘贴文字。");
            return ResponseEntity.badRequest().body(out);
        }

        String lastDetail = "";
        String lastModel = "";
        for (VisionEndpoint ep : chain) {
            long deadline = System.currentTimeMillis() + 30_000L;
            long start = System.currentTimeMillis();
            try {
                boolean zhipu = "zhipu".equals(ep.getProvider().getId());
                String imageUrl = zhipu ? ZHIPU_PREFIX.matcher(image).replaceFirst("") : image;
                String content;
                try {
                    content = callVision(ep, zhipu, imageUrl, true, deadline);
                } catch (RuntimeException firstFailure) {
                    lastDetail = truncate(errorDetail(firstFailure), 200);
                    long remaining = deadline - System.currentTimeMillis();
                    if (remaining <= 0) {
                        lastModel = ep.getModelId();
                        continue;
                    }
                    try {
                        content = callVision(ep, zhipu, imageUrl, false, deadline);
                    } catch (RuntimeException secondFailure) {
                        lastDetail = truncate(errorDetail(secondFailure), 200);
                        lastModel = ep.getModelId();
                        continue;
                    }
                }

                JsonNode parsed = parseVisionJson(content);
                if (parsed == null) {
                    lastDetail = "unparsable: " + truncate(content, 160);
                    lastModel = ep.getModelId();
                    continue;
                }
                JsonNode obj = parsed.isObject() ? parsed : mapper.createObjectNode();
                budget.recordModelCall();
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("question", truncate(jsString(obj.get("question")), 2000));
                out.put("work", truncate(jsString(obj.get("work")), 2000));
                out.put("provider", ep.getProvider().getId());
                out.put("model", ep.getModelId());
                log.info("[vision] ok provider={} model={} ms={}",
                        ep.getProvider().getId(), ep.getModelId(), System.currentTimeMillis() - start);
                return ResponseEntity.ok(out);
            } catch (RuntimeException e) {
                lastDetail = truncate(errorDetail(e), 200);
                lastModel = ep.getModelId();
                log.warn("[vision] failed provider={} model={} reason={}",
                        ep.getProvider().getId(), ep.getModelId(), lastDetail);
            }
        }

        return error(502, "视觉模型暂时繁忙，请稍后重试或直接粘贴文字", lastDetail, lastModel, true);
    }

    private String callVision(VisionEndpoint ep, boolean zhipu, String imageUrl, boolean withFormat,
                              long deadline) {
        ObjectNode req = mapper.createObjectNode();
        req.put("model", ep.getModelId());
        req.put("temperature", 0.1);
        req.put("max_tokens", 400);
        if (zhipu) {
            ObjectNode thinking = req.putObject("thinking");
            thinking.put("type", providers.thinkingEnabled() ? "enabled" : "disabled");
        }
        if (withFormat) {
            ObjectNode fmt = req.putObject("response_format");
            fmt.put("type", "json_object");
        }
        ArrayNode messages = req.putArray("messages");
        ObjectNode sys = messages.addObject();
        sys.put("role", "system");
        sys.put("content", SYSTEM_PROMPT);
        ObjectNode user = messages.addObject();
        user.put("role", "user");
        ArrayNode content = user.putArray("content");
        ObjectNode textPart = content.addObject();
        textPart.put("type", "text");
        textPart.put("text", "请识别图片中的题目和学生写法。");
        ObjectNode imagePart = content.addObject();
        imagePart.put("type", "image_url");
        ObjectNode imageUrlNode = imagePart.putObject("image_url");
        imageUrlNode.put("url", imageUrl);

        long remaining = Math.max(1, deadline - System.currentTimeMillis());
        return client.complete(ep.getBaseURL(), ep.getApiKey(), req, Duration.ofMillis(remaining));
    }

    private ResponseEntity<Map<String, Object>> error(int status, String error, String detail, String model,
                                                      boolean includeDetail) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", error);
        if (includeDetail) {
            out.put("detail", detail == null ? "" : detail);
            out.put("model", model == null ? "" : model);
        }
        return ResponseEntity.status(status).body(out);
    }

    private static String errorDetail(RuntimeException e) {
        String msg = e.getMessage();
        return msg == null ? e.toString() : msg;
    }

    /** 对应旧版 parseVisionJson()：剥 think/answer 标签与代码块围栏，取第一个 { 到最后一个 }。 */
    public JsonNode parseVisionJson(String content) {
        if (content == null) {
            return null;
        }
        String s = THINK_BLOCK.matcher(content).replaceAll("");
        s = THINK_ANSWER_TAG.matcher(s).replaceAll("");
        if (s.regionMatches(true, 0, "```json", 0, 7)) {
            s = s.substring(7);
        } else if (s.startsWith("```")) {
            s = s.substring(3);
        }
        if (s.endsWith("```")) {
            s = s.substring(0, s.length() - 3);
        }
        s = s.strip();
        int a = s.indexOf('{');
        int b = s.lastIndexOf('}');
        if (a < 0 || b <= a) {
            return null;
        }
        try {
            return mapper.readTree(s.substring(a, b + 1));
        } catch (Exception e) {
            return null;
        }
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
}
