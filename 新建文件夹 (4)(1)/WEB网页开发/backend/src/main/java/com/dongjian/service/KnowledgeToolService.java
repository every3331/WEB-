package com.dongjian.service;

import com.dongjian.knowledge.Candidate;
import com.dongjian.knowledge.KnowledgeService;
import com.dongjian.knowledge.NodeInfo;
import com.dongjian.knowledge.PlanHooks;
import com.dongjian.knowledge.PlanResult;
import com.dongjian.knowledge.PlanStep;
import com.dongjian.knowledge.PlannerService;
import com.dongjian.knowledge.QuestionInfo;
import com.dongjian.knowledge.RecallService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 智能体只读工具箱：
 * - 供 ChatService 的 Function Calling 使用（5 个工具：4 个知识工具 + get_evidence）；
 * - 供 MCP 适配层复用同一套只读执行逻辑（暴露 4 个知识工具，协议级 tools/list + tools/call）；
 * - 任何工具都不会写入学习档案/证据/错题，get_evidence 只读取请求携带的 ChatState。
 */
@Service
public class KnowledgeToolService {

    public static final String RECALL_NODES = "recall_nodes";
    public static final String GET_NODE = "get_node";
    public static final String GET_PRACTICE = "get_practice";
    public static final String BUILD_PLAN = "build_plan";
    public static final String GET_EVIDENCE = "get_evidence";

    private static final List<String> MCP_TOOL_NAMES = List.of(RECALL_NODES, GET_NODE, GET_PRACTICE, BUILD_PLAN);
    private static final List<String> CHAT_TOOL_NAMES = List.of(RECALL_NODES, GET_NODE, GET_PRACTICE, BUILD_PLAN, GET_EVIDENCE);

    private record ToolDef(String name, String description, ObjectNode schema) {
    }

    private final KnowledgeService knowledge;
    private final RecallService recall;
    private final PlannerService planner;
    private final ObjectMapper mapper;

    public KnowledgeToolService(KnowledgeService knowledge, RecallService recall, PlannerService planner, ObjectMapper mapper) {
        this.knowledge = knowledge;
        this.recall = recall;
        this.planner = planner;
        this.mapper = mapper;
    }

    /* ───────── 工具 schema（OpenAI Function Calling） ───────── */

    public ArrayNode openAiTools() {
        ArrayNode out = mapper.createArrayNode();
        for (ToolDef def : defs(CHAT_TOOL_NAMES)) {
            ObjectNode wrapper = out.addObject();
            wrapper.put("type", "function");
            ObjectNode fn = wrapper.putObject("function");
            fn.put("name", def.name());
            fn.put("description", def.description());
            fn.set("parameters", def.schema());
        }
        return out;
    }

    /* ───────── MCP tools/list ───────── */

    public ArrayNode mcpTools() {
        ArrayNode out = mapper.createArrayNode();
        for (ToolDef def : defs(MCP_TOOL_NAMES)) {
            ObjectNode tool = out.addObject();
            tool.put("name", def.name());
            tool.put("description", def.description());
            tool.set("inputSchema", def.schema());
            ObjectNode annotations = tool.putObject("annotations");
            annotations.put("title", def.name());
            annotations.put("readOnlyHint", true);
            annotations.put("destructiveHint", false);
            annotations.put("idempotentHint", true);
            annotations.put("openWorldHint", false);
        }
        return out;
    }

    public boolean supportsMcp(String name) {
        return name != null && MCP_TOOL_NAMES.contains(name);
    }

    public boolean supportsChat(String name) {
        return name != null && CHAT_TOOL_NAMES.contains(name);
    }

    /** 5 个工具（Chat/Function Calling 用）；4 个知识工具（MCP 用）。 */
    private List<ToolDef> defs(List<String> names) {
        List<ToolDef> all = List.of(
                recallDef(), getNodeDef(), getPracticeDef(), buildPlanDef(), getEvidenceDef()
        );
        List<ToolDef> out = new ArrayList<>();
        for (ToolDef def : all) {
            if (names.contains(def.name())) {
                out.add(def);
            }
        }
        return out;
    }

    private ToolDef recallDef() {
        ObjectNode schema = baseObject();
        ObjectNode props = schema.putObject("properties");
        props.putObject("text").put("type", "string").put("description", "题干或学生写法");
        ObjectNode limit = props.putObject("limit");
        limit.put("type", "integer");
        limit.put("minimum", 1);
        limit.put("maximum", 10);
        schema.putArray("required").add("text");
        return new ToolDef(RECALL_NODES, "按题干/写法召回最可能相关的知识点候选（ID、编号、名称、分数、教材一句话）。", schema);
    }

    private ToolDef getNodeDef() {
        ObjectNode schema = baseObject();
        schema.putObject("properties").putObject("nodeId").put("type", "string");
        schema.putArray("required").add("nodeId");
        return new ToolDef(GET_NODE, "读取某个知识点的定义、前置、易错点、学习提示与先修链。", schema);
    }

    private ToolDef getPracticeDef() {
        ObjectNode schema = baseObject();
        ObjectNode props = schema.putObject("properties");
        props.putObject("nodeId").put("type", "string");
        ObjectNode count = props.putObject("count");
        count.put("type", "integer");
        count.put("minimum", 1);
        count.put("maximum", 3);
        schema.putArray("required").add("nodeId");
        return new ToolDef(GET_PRACTICE, "按知识点取一道可验证证据的练习题（先取本节，没有就往前置找）。", schema);
    }

    private ToolDef buildPlanDef() {
        ObjectNode schema = baseObject();
        ObjectNode props = schema.putObject("properties");
        ObjectNode pending = props.putObject("pendingNodeIds");
        pending.put("type", "array");
        pending.put("minItems", 1);
        pending.put("maxItems", 12);
        pending.putObject("items").put("type", "string");
        schema.putArray("required").add("pendingNodeIds");
        return new ToolDef(BUILD_PLAN, "根据待修复节点 + 当前证据，按前置闭包和拓扑排序算一条最短补课链。", schema);
    }

    private ToolDef getEvidenceDef() {
        ObjectNode schema = baseObject();
        ObjectNode props = schema.putObject("properties");
        props.putObject("nodeId").put("type", "string").put("description", "可选：指定知识点 ID；不传则返回薄弱点列表");
        ObjectNode limit = props.putObject("limit");
        limit.put("type", "integer");
        limit.put("minimum", 1);
        limit.put("maximum", 12);
        limit.put("description", "返回薄弱点数量，默认 6");
        // 所有字段可选：不传 nodeId 就是读取当前学生的证据摘要与薄弱点。
        return new ToolDef(GET_EVIDENCE,
                "只读读取当前学生的证据（ok/n）、掌握状态（2/2 证据才算掌握）、待还债/薄弱节点。不会修改任何档案；不传 nodeId 返回薄弱点摘要，传 nodeId 返回该节点的详细证据卡。",
                schema);
    }

    private ObjectNode baseObject() {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        schema.put("additionalProperties", false);
        return schema;
    }

    /* ───────── 工具执行（只读，不修改 state） ───────── */

    public JsonNode execute(String name, JsonNode input, ChatState state) {
        if (!supportsChat(name)) {
            return errorNode("unknown_tool");
        }
        JsonNode args = input != null && input.isObject() ? input : mapper.createObjectNode();
        ChatState st = state == null ? ChatState.empty() : state;
        try {
            return switch (name) {
                case RECALL_NODES -> toolRecall(args);
                case GET_NODE -> toolGetNode(args);
                case GET_PRACTICE -> toolGetPractice(args);
                case BUILD_PLAN -> toolBuildPlan(args, st);
                case GET_EVIDENCE -> toolGetEvidence(args, st);
                default -> errorNode("unknown_tool");
            };
        } catch (RuntimeException e) {
            return errorNode("tool_execution_failed");
        }
    }

    private ObjectNode errorNode(String error) {
        ObjectNode o = mapper.createObjectNode();
        o.put("error", error);
        return o;
    }

    private JsonNode toolRecall(JsonNode input) {
        String text = input.path("text").asText("");
        int limit = 6;
        if (input.has("limit") && input.get("limit").isNumber()) {
            int v = input.get("limit").asInt();
            if (v > 0) {
                limit = Math.min(10, Math.max(1, v));
            }
        }
        ArrayNode arr = mapper.createArrayNode();
        List<Candidate> cands = recall.buildCandidates(text, limit);
        for (Candidate c : cands) {
            ObjectNode o = arr.addObject();
            o.put("id", c.id());
            o.put("label", c.label());
            o.put("code", c.code());
            o.put("score", c.score());
            o.put("intro", c.intro());
        }
        return arr;
    }

    private JsonNode toolGetNode(JsonNode input) {
        String nodeId = input.path("nodeId").asText("");
        if (!knowledge.hasNode(nodeId)) {
            return errorNode("unknown_node");
        }
        NodeInfo n = knowledge.node(nodeId);
        ObjectNode o = mapper.createObjectNode();
        o.put("id", n.id());
        o.put("label", n.label());
        o.put("code", n.code());
        o.put("level", n.level());
        o.put("book", n.book());
        o.put("chapter", n.chapter());
        o.put("prereq", n.prereq());
        NodeInfo pre = n.prereq() == null || n.prereq().isEmpty() ? null : knowledge.node(n.prereq());
        if (pre == null) {
            o.putNull("prereqLabel");
        } else {
            o.put("prereqLabel", pre.label());
        }
        JsonNode intro = knowledge.introFor(nodeId);
        if (intro == null) {
            o.putNull("intro");
        } else {
            o.set("intro", intro);
        }
        ArrayNode tips = o.putArray("tips");
        for (String t : knowledge.tipsOf(nodeId)) {
            tips.add(t);
        }
        ArrayNode ancestors = o.putArray("ancestors");
        for (NodeInfo a : knowledge.ancestorsOf(nodeId)) {
            ancestors.add(a.code() + " " + a.label());
        }
        return o;
    }

    private JsonNode toolGetPractice(JsonNode input) {
        String nodeId = input.path("nodeId").asText("");
        if (!knowledge.hasNode(nodeId)) {
            return errorNode("unknown_node");
        }
        List<QuestionInfo> own = knowledge.questionsForNode(nodeId);
        List<QuestionInfo> pool = !own.isEmpty() ? own : knowledge.questionsForAncestors(nodeId);
        int count = 1;
        if (input.has("count") && input.get("count").isNumber()) {
            int v = input.get("count").asInt();
            if (v > 0) {
                count = Math.min(3, Math.max(1, v));
            }
        }
        ObjectNode o = mapper.createObjectNode();
        o.put("nodeId", nodeId);
        o.put("count", pool.size());
        ArrayNode items = o.putArray("items");
        for (int i = 0; i < pool.size() && i < count; i++) {
            QuestionInfo q = pool.get(i);
            ObjectNode item = items.addObject();
            item.put("id", q.id());
            item.put("stem", q.stem());
            ArrayNode options = item.putArray("options");
            for (var opt : q.options()) {
                ObjectNode op = options.addObject();
                op.put("k", opt.k());
                op.put("t", opt.t());
            }
            item.put("answer", q.answer());
        }
        return o;
    }

    private JsonNode toolBuildPlan(JsonNode input, ChatState state) {
        List<String> pending = new ArrayList<>();
        JsonNode ids = input.get("pendingNodeIds");
        if (ids != null && ids.isArray()) {
            for (JsonNode id : ids) {
                if (id.isTextual()) {
                    pending.add(id.asText());
                }
            }
        }
        ChatState st = state == null ? ChatState.empty() : state;
        PlanResult outcome = planner.buildPlan(pending, new PlanHooks() {
            @Override
            public int masteryOf(String id) {
                ChatState.Evidence e = st.evidenceOf(id);
                if (e.n() > 0) {
                    return (int) Math.round((e.ok() / (double) e.n()) * 100);
                }
                NodeInfo n = knowledge.node(id);
                return n != null && n.m() != null ? n.m() : 60;
            }

            @Override
            public PlanHooks.Evidence evidenceOf(String id) {
                ChatState.Evidence e = st.evidenceOf(id);
                return new PlanHooks.Evidence(e.ok(), e.n());
            }
        }, 6);

        ObjectNode o = mapper.createObjectNode();
        o.put("pending", outcome.pending());
        ArrayNode steps = o.putArray("steps");
        for (PlanStep s : outcome.steps()) {
            ObjectNode item = steps.addObject();
            item.put("order", s.order());
            item.put("id", s.id());
            item.put("label", s.code() + " " + s.label());
            item.put("why", s.why());
            item.put("mastery", s.mastery());
        }
        return o;
    }

    /** 只读证据工具：读取 chat 请求里的 state，不写入任何字段。 */
    private JsonNode toolGetEvidence(JsonNode input, ChatState state) {
        String nodeId = input.path("nodeId").asText("").strip();
        if (!nodeId.isEmpty()) {
            if (!knowledge.hasNode(nodeId)) {
                return errorNode("unknown_node");
            }
            return evidenceCard(nodeId, state);
        }

        int limit = 6;
        if (input.has("limit") && input.get("limit").isNumber()) {
            int v = input.get("limit").asInt();
            if (v > 0) {
                limit = Math.min(12, Math.max(1, v));
            }
        }

        Map<String, String> issueErrorTypes = new LinkedHashMap<>();
        for (ChatState.Issue issue : state.issues()) {
            if (issue.nodeId() != null && knowledge.hasNode(issue.nodeId()) && !issueErrorTypes.containsKey(issue.nodeId())) {
                issueErrorTypes.put(issue.nodeId(), issue.errorType() == null ? "" : issue.errorType());
            }
        }

        LinkedHashSet<String> weakIds = new LinkedHashSet<>();
        // 待还债/薄弱优先：先放 issues 中尚未掌握（ok < 2）的节点，再补证据不足 2/2 的节点。
        for (String id : issueErrorTypes.keySet()) {
            if (!isMastered(state, id)) {
                weakIds.add(id);
            }
        }
        for (Map.Entry<String, ChatState.Evidence> entry : state.evidence().entrySet()) {
            if (knowledge.hasNode(entry.getKey()) && entry.getValue().n() > 0 && entry.getValue().ok() < 2) {
                weakIds.add(entry.getKey());
            }
        }

        ArrayNode weak = mapper.createArrayNode();
        int shown = 0;
        for (String id : weakIds) {
            if (shown >= limit) {
                break;
            }
            weak.add(evidenceCard(id, state));
            shown++;
        }

        int evidenceNodes = 0;
        int masteredCount = 0;
        ArrayNode masteredNodes = mapper.createArrayNode();
        for (Map.Entry<String, ChatState.Evidence> entry : state.evidence().entrySet()) {
            if (!knowledge.hasNode(entry.getKey()) || entry.getValue().n() <= 0) {
                continue;
            }
            evidenceNodes++;
            if (entry.getValue().ok() >= 2) {
                masteredCount++;
                if (masteredNodes.size() < 8) {
                    NodeInfo n = knowledge.node(entry.getKey());
                    ObjectNode m = masteredNodes.addObject();
                    m.put("nodeId", entry.getKey());
                    m.put("code", n.code());
                    m.put("label", n.label());
                }
            }
        }
        int pendingDebtCount = 0;
        for (String id : issueErrorTypes.keySet()) {
            if (!isMastered(state, id)) {
                pendingDebtCount++;
            }
        }

        ObjectNode out = mapper.createObjectNode();
        out.put("readOnly", true);
        out.put("source", "request.state");
        out.put("rule", "2 次正确证据（ok >= 2）才算掌握；一次答对不是满格；使用提示/重复作答不会由本工具修改档案");
        ObjectNode summary = out.putObject("summary");
        summary.put("evidenceNodes", evidenceNodes);
        summary.put("masteredCount", masteredCount);
        summary.put("pendingDebtCount", pendingDebtCount);
        summary.put("unresolvedWeakCount", weakIds.size());
        out.set("weakNodes", weak);
        out.set("masteredNodes", masteredNodes);
        if (weakIds.isEmpty()) {
            out.put("note", "当前没有待还债或证据不足 2/2 的薄弱节点。");
        }
        return out;
    }

    private boolean isMastered(ChatState state, String nodeId) {
        return state.evidenceOf(nodeId).ok() >= 2;
    }

    private ObjectNode evidenceCard(String nodeId, ChatState state) {
        NodeInfo n = knowledge.node(nodeId);
        ChatState.Evidence ev = state.evidenceOf(nodeId);
        boolean hasEvidence = ev.n() > 0;
        boolean mastered = ev.ok() >= 2;
        int mastery;
        if (hasEvidence) {
            mastery = Math.min(100, (int) Math.round(ev.ok() * 100.0 / Math.max(2, ev.n())));
        } else {
            mastery = n != null && n.m() != null ? n.m() : 55;
        }
        String errorType = "";
        boolean inDebt = false;
        for (ChatState.Issue issue : state.issues()) {
            if (nodeId.equals(issue.nodeId())) {
                errorType = issue.errorType() == null ? "" : issue.errorType();
                inDebt = !mastered;
                break;
            }
        }
        ObjectNode card = mapper.createObjectNode();
        card.put("nodeId", nodeId);
        card.put("label", n == null ? nodeId : n.label());
        card.put("code", n == null ? "" : n.code());
        card.put("level", n == null ? "" : n.level());
        ObjectNode evidence = card.putObject("evidence");
        evidence.put("ok", ev.ok());
        evidence.put("n", ev.n());
        card.put("mastery", mastery);
        card.put("mastered", mastered);
        card.put("inDebt", inDebt);
        card.put("issueErrorType", errorType);
        card.put("prereq", n == null || n.prereq() == null ? "" : n.prereq());
        return card;
    }
}
