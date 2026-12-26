package com.dongjian.service;

import com.dongjian.ai.ModelCallException;
import com.dongjian.ai.OpenAiCompatibleClient;
import com.dongjian.knowledge.KnowledgeService;
import com.dongjian.knowledge.QuestionInfo;
import com.dongjian.provider.KeyOverrides;
import com.dongjian.provider.ProviderRegistry;
import com.dongjian.provider.ResolvedModel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 多轮假设检验：在学生完成上一道 probe 后，生成一道新的判别式选择题。
 * 约束与诊断服务一致：优先模型链，schema 校验，缓存，预算，失败时走本地题库兜底。
 */
@Service
public class ProbeService {

    private static final Logger log = LoggerFactory.getLogger(ProbeService.class);

    private final ProviderRegistry providers;
    private final KnowledgeService knowledge;
    private final CacheService cache;
    private final BudgetService budget;
    private final OpenAiCompatibleClient client;
    private final Environment env;
    private final ObjectMapper mapper;

    public ProbeService(ProviderRegistry providers, KnowledgeService knowledge, CacheService cache,
                        BudgetService budget, OpenAiCompatibleClient client, Environment env, ObjectMapper mapper) {
        this.providers = providers;
        this.knowledge = knowledge;
        this.cache = cache;
        this.budget = budget;
        this.client = client;
        this.env = env;
        this.mapper = mapper;
    }

    public ResponseEntity<Map<String, Object>> generate(ObjectNode body, long startedMs) {
        String question = truncate(jsString(body.get("question")).strip(), 2000);
        String work = truncate(jsString(body.get("work")).strip(), 4000);
        String nodeId = truncate(jsString(body.get("nodeId")).strip(), 64);
        String errorType = truncate(jsString(body.get("errorType")).strip(), 40);
        if (question.length() < 4) {
            return ResponseEntity.badRequest().body(error("题目太短，无法生成检验题"));
        }
        if (nodeId.isEmpty() || !knowledge.hasNode(nodeId)) {
            return ResponseEntity.badRequest().body(error("知识点不在知识图谱中"));
        }

        JsonNode previousProbe = body.get("previousProbe");
        String previousStem = previousProbe != null ? jsString(previousProbe.get("stem")).strip() : "";
        String previousAnswer = jsString(body.get("previousAnswer")).strip();
        boolean previousCorrect = body.path("previousCorrect").asBoolean(false);
        JsonNode hypotheses = body.get("hypotheses");

        String bodyProvider = jsString(body.get("provider"));
        String bodyModel = jsString(body.get("model"));
        Map<String, String> keys = KeyOverrides.fromJson(body.get("keys"));

        if ("__local__".equals(bodyProvider)) {
            return localResponse(question, work, nodeId, errorType, previousStem, startedMs);
        }

        String providerArg = bodyProvider.isEmpty()
                ? env.getProperty("DJ_PROBE_PROVIDER", env.getProperty("DJ_DIAGNOSE_PROVIDER", ""))
                : bodyProvider;
        String modelArg = bodyModel.isEmpty()
                ? env.getProperty("DJ_PROBE_MODEL", env.getProperty("DJ_DIAGNOSE_MODEL", ""))
                : bodyModel;

        List<ResolvedModel> chain = providers.resolveModelChain(providerArg, modelArg, 3, keys);
        if (chain.isEmpty()) {
            return localResponse(question, work, nodeId, errorType, previousStem, startedMs);
        }

        String cacheKey = CacheService.hashKey("probe", question, work, nodeId, errorType, previousStem,
                previousAnswer, bodyProvider.isEmpty() ? "auto" : bodyProvider,
                bodyModel.isEmpty() ? "auto" : bodyModel);
        Map<String, Object> cached = cache.get(cacheKey);
        if (cached != null) {
            Map<String, Object> out = new LinkedHashMap<>(cached);
            out.put("cached", true);
            out.put("latencyMs", System.currentTimeMillis() - startedMs);
            return ResponseEntity.ok(out);
        }
        if (!budget.canUseModel()) {
            return localResponse(question, work, nodeId, errorType, previousStem, startedMs);
        }

        String prompt = buildPrompt(question, work, nodeId, errorType, hypotheses, previousProbe,
                previousAnswer, previousCorrect);
        String lastReason = "";
        for (ResolvedModel sel : chain) {
            long tryStart = System.currentTimeMillis();
            try {
                ObjectNode req = buildRequest(sel, prompt);
                String content = client.complete(sel.getBaseURL(), sel.getApiKey(), req, Duration.ofSeconds(35));
                JsonNode raw = parseJsonObject(content);
                Map<String, Object> probe = normalizeProbe(raw, previousStem, nodeId);
                if (probe == null) {
                    lastReason = "模型输出不是合法的新 probe";
                    log.warn("[probe] rejected provider={} model={} ms={} raw={}", sel.getProvider().getId(),
                            sel.getModelId(), System.currentTimeMillis() - tryStart, truncate(content, 700));
                    continue;
                }

                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("ok", true);
                payload.put("source", "model");
                payload.put("provider", sel.getProvider().getId());
                payload.put("providerLabel", sel.getProvider().getLabel());
                payload.put("model", sel.getModelId());
                payload.put("probe", probe);
                payload.put("latencyMs", System.currentTimeMillis() - startedMs);

                budget.recordModelCall();
                cache.set(cacheKey, payload);
                log.info("[probe] ok provider={} model={} ms={}", sel.getProvider().getId(), sel.getModelId(),
                        System.currentTimeMillis() - tryStart);
                return ResponseEntity.ok(payload);
            } catch (RuntimeException e) {
                lastReason = e.getMessage() == null ? e.toString() : e.getMessage();
                log.warn("[probe] call failed provider={} model={} ms={} reason={}", sel.getProvider().getId(),
                        sel.getModelId(), System.currentTimeMillis() - tryStart, truncate(lastReason, 200));
            }
        }

        log.warn("[probe] fallback local reason={}", truncate(lastReason, 200));
        ResponseEntity<Map<String, Object>> local = localResponse(question, work, nodeId, errorType, previousStem, startedMs);
        if (local.getBody() != null) {
            local.getBody().put("fallbackReason", truncate(lastReason, 200));
        }
        return local;
    }

    private ResponseEntity<Map<String, Object>> localResponse(String question, String work, String nodeId,
                                                              String errorType, String previousStem, long startedMs) {
        Map<String, Object> probe = localProbe(nodeId, previousStem);
        if (probe == null) {
            return ResponseEntity.status(502).body(error("这一轮没有生成出新的检验题，请稍后再试"));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ok", true);
        payload.put("source", "local-engine");
        payload.put("provider", null);
        payload.put("model", null);
        payload.put("probe", probe);
        payload.put("latencyMs", System.currentTimeMillis() - startedMs);
        return ResponseEntity.ok(payload);
    }

    private Map<String, Object> localProbe(String nodeId, String previousStem) {
        JsonNode bank = knowledge.probeFor(nodeId);
        if (bank != null && bank.isObject()) {
            String bankNodeId = bank.path("nodeId").asText("").strip();
            String stem = bank.path("stem").asText("").strip();
            boolean sameNode = bankNodeId.isEmpty() || bankNodeId.equals(nodeId);
            if (sameNode && !stem.isEmpty() && !stem.equals(previousStem)) {
                return mapper.convertValue(bank, Map.class);
            }
        }
        List<QuestionInfo> questions = knowledge.questionsForNode(nodeId);
        for (QuestionInfo q : questions) {
            if (q.options() == null || q.options().size() < 2 || q.answer() == null || q.answer().isBlank()) {
                continue;
            }
            if (q.stem() != null && q.stem().strip().equals(previousStem)) {
                continue;
            }
            Map<String, Object> probe = new LinkedHashMap<>();
            probe.put("nodeId", nodeId);
            probe.put("why", "本地题库的同类检验题。");
            probe.put("stem", q.stem());
            probe.put("options", q.options().stream().map(o -> Map.of("k", o.k(), "t", o.t())).toList());
            probe.put("answer", q.answer());
            probe.put("hint", q.firstTrap() == null ? "回到定义式，再核对一遍。" : q.firstTrap());
            return probe;
        }
        return null;
    }

    private String buildPrompt(String question, String work, String nodeId, String errorType, JsonNode hypotheses,
                               JsonNode previousProbe, String previousAnswer, boolean previousCorrect) {
        List<String> lines = new ArrayList<>();
        lines.add("你是「洞见·学情诊断所」的检验题生成器。学生刚完成上一道判别式检验题，现在需要一道新的、短小精悍的选择题，用第二轮证据继续区分最可能的错因假设。");
        lines.add("");
        lines.add("【当前知识点】" + nodeId + " " + knowledge.node(nodeId).label());
        lines.add("【原题】" + question);
        lines.add("【学生写法】" + (work.isEmpty() ? "（未提供）" : work));
        lines.add("【当前错因】" + (errorType.isEmpty() ? "待确认" : errorType));
        if (hypotheses != null && hypotheses.isArray() && !hypotheses.isEmpty()) {
            lines.add("【错因假设】");
            int n = 0;
            for (JsonNode h : hypotheses) {
                if (n++ >= 5) break;
                lines.add("- " + jsString(h.get("errorType")) + "（" + jsString(h.get("evidence"))
                        + "），概率 " + jsString(h.get("p")));
            }
        }
        if (previousProbe != null && previousProbe.isObject()) {
            lines.add("【上一道检验题】");
            lines.add("题干：" + jsString(previousProbe.get("stem")));
            lines.add("学生选择：" + (previousAnswer.isEmpty() ? "未作答" : previousAnswer)
                    + "；正确答案：" + jsString(previousProbe.get("answer"))
                    + "；结果：" + (previousCorrect ? "正确" : "错误"));
        }
        lines.add("");
        lines.add("请生成下一道检验题，要求：");
        lines.add("1. 只考当前知识点或它的直接前置，难度不超过高中/大学基础，1 分钟内可完成；");
        lines.add("2. 必须是一道新的单选题，不能重复上一道题的题干；");
        lines.add("3. 四个选项 A、B、C、D，只有一个正确答案；");
        lines.add("4. 题目要能区分「概念没建立 / 运算跳步 / 条件遗漏 / 审题错误」中最可能的两个假设；");
        lines.add("5. 数学式使用纯文本或 Unicode（例如 x²、x³、lim、√x、≤、≠、π），不要使用 LaTeX 命令，不要在题干或选项中出现反斜杠；");
        lines.add("6. 只输出一个 JSON 对象，不要 markdown 围栏，不要额外解释。");
        lines.add("");
        lines.add("输出格式：");
        lines.add("{\"stem\":\"题干\",\"options\":[{\"k\":\"A\",\"t\":\"选项\"},{\"k\":\"B\",\"t\":\"选项\"},{\"k\":\"C\",\"t\":\"选项\"},{\"k\":\"D\",\"t\":\"选项\"}],\"answer\":\"A\",\"hint\":\"一句解析\"}");
        return String.join("\n", lines);
    }

    private ObjectNode buildRequest(ResolvedModel sel, String prompt) {
        ObjectNode req = mapper.createObjectNode();
        String providerId = sel.getProvider().getId();
        boolean reasoning = OpenAiCompatibleClient.isOpenAiReasoningModel(providerId, sel.getModelId());
        req.put("model", sel.getModelId());
        if (!reasoning) {
            req.put("temperature", 0.4);
        }
        if (reasoning) {
            req.put("max_completion_tokens", 800);
        } else {
            req.put("max_tokens", 800);
        }
        req.put("stream", false);
        ArrayNode messages = req.putArray("messages");
        ObjectNode msg = messages.addObject();
        msg.put("role", "user");
        msg.put("content", prompt);
        if ("zhipu".equals(providerId)) {
            OpenAiCompatibleClient.injectZhipuThinking(req, sel.getModelId(), providers.thinkingEnabled());
        } else if (!reasoning) {
            ObjectNode fmt = req.putObject("response_format");
            fmt.put("type", "json_object");
        }
        return req;
    }

    private Map<String, Object> normalizeProbe(JsonNode raw, String previousStem, String nodeId) {
        if (raw == null || !raw.isObject()) {
            return null;
        }
        String stem = raw.path("stem").asText("").strip();
        if (stem.length() < 4 || stem.length() > 600 || stem.equals(previousStem)) {
            return null;
        }
        List<Map<String, String>> normalized = normalizeOptions(raw.get("options"));
        if (normalized == null) {
            return null;
        }
        String answer = normalizeAnswer(raw.get("answer"), normalized);
        if (answer == null) {
            return null;
        }
        Map<String, Object> probe = new LinkedHashMap<>();
        probe.put("nodeId", nodeId);
        probe.put("why", "第二轮判别式检验，用来复核上一轮的错因假设。");
        probe.put("stem", stem);
        probe.put("options", normalized);
        probe.put("answer", answer);
        String hint = raw.path("hint").asText("").strip();
        probe.put("hint", hint.isEmpty() ? "回到定义式，再核对一遍。" : truncate(hint, 300));
        return probe;
    }

    private List<Map<String, String>> normalizeOptions(JsonNode options) {
        List<Map<String, String>> normalized = new ArrayList<>();
        if (options == null || options.isNull()) {
            return null;
        }
        if (options.isArray()) {
            int index = 0;
            for (JsonNode option : options) {
                if (index >= 4) return null;
                String k;
                String t;
                if (option.isTextual()) {
                    k = String.valueOf((char) ('A' + index));
                    t = option.asText().strip();
                } else if (option.isObject()) {
                    k = option.path("k").asText(option.path("key").asText("")).strip().toUpperCase();
                    t = option.path("t").asText(option.path("text").asText(option.path("label").asText(""))).strip();
                } else {
                    return null;
                }
                if (k.isEmpty() || k.length() > 2 || t.isEmpty() || t.length() > 300) return null;
                normalized.add(Map.of("k", k, "t", t));
                index++;
            }
        } else if (options.isObject()) {
            var fields = options.fields();
            while (fields.hasNext()) {
                var entry = fields.next();
                JsonNode value = entry.getValue();
                String t = value.isTextual() ? value.asText().strip()
                        : value.path("t").asText(value.path("text").asText("")).strip();
                if (t.isEmpty() || t.length() > 300 || entry.getKey().length() > 2) return null;
                normalized.add(Map.of("k", entry.getKey().strip().toUpperCase(), "t", t));
                if (normalized.size() > 4) return null;
            }
        } else {
            return null;
        }
        return normalized.size() >= 2 && normalized.size() <= 4 ? normalized : null;
    }

    private String normalizeAnswer(JsonNode answerNode, List<Map<String, String>> options) {
        String raw = answerNode == null ? "" : answerNode.asText("").strip();
        if (raw.isEmpty()) return null;
        String upper = raw.toUpperCase();
        for (Map<String, String> option : options) {
            String key = option.get("k");
            if (upper.equals(key) || upper.startsWith(key + ".") || upper.startsWith(key + "、")
                    || upper.startsWith(key + " ")) {
                return key;
            }
            if (raw.equals(option.get("t"))) {
                return key;
            }
        }
        if (raw.matches("[1-4]")) {
            int index = Integer.parseInt(raw) - 1;
            if (index < options.size()) return options.get(index).get("k");
        }
        return null;
    }

    private JsonNode parseJsonObject(String text) {
        String s = text == null ? "" : text.strip();
        if (s.length() >= 7 && s.regionMatches(true, 0, "```json", 0, 7)) {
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
        String candidate = s.substring(a, b + 1);
        try {
            return mapper.readTree(candidate);
        } catch (Exception first) {
            try {
                // 模型偶尔把 Lim、\frac 等 LaTeX 反斜杠直接写进 JSON 字符串（如 "\lim"），单反斜杠不是合法转义。
                // 这里只修复字符串内部的非法反斜杠，再尝试解析；不改变正常 JSON 的语义。
                return mapper.readTree(repairStringBackslashes(candidate));
            } catch (Exception second) {
                return null;
            }
        }
    }

    private static String repairStringBackslashes(String json) {
        StringBuilder out = new StringBuilder(json.length() + 32);
        boolean inString = false;
        for (int i = 0; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '"') {
                inString = !inString;
                out.append(c);
                continue;
            }
            if (inString && c == '\\') {
                char next = i + 1 < json.length() ? json.charAt(i + 1) : '\0';
                if (next == '\\' || next == '"' || next == '/' || next == 'b' || next == 'f'
                        || next == 'n' || next == 'r' || next == 't') {
                    out.append(c).append(next);
                    i++;
                } else if (next == 'u' && i + 5 < json.length() && isHex4(json, i + 2)) {
                    out.append(c).append(next);
                    i++;
                } else {
                    out.append("\\\\");
                }
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    private static boolean isHex4(String s, int start) {
        if (start + 4 > s.length()) return false;
        for (int i = start; i < start + 4; i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) return false;
        }
        return true;
    }

    private static String jsString(JsonNode v) {
        if (v == null || v.isNull()) return "";
        if (v.isTextual()) return v.asText();
        if (v.isNumber() || v.isBoolean()) return v.asText();
        return "";
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", message);
        return out;
    }
}
