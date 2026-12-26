package com.dongjian.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * knowledge.json / papers.json 的统一访问层。
 * 节点、题目、probe、intro、tips 全部来自现有数据文件（76 节点/78 边/85 题/30 evalSet）。
 */
@Service
public class KnowledgeService {

    public record Edge(String from, String to, int cross) {
    }

    private static final List<String> DEFAULT_TIPS = List.of(
            "回到这一节的基本形式，先把条件写全再动笔",
            "算完之后代回原题检验，别停在结果上");

    private final ObjectMapper mapper;
    private final ObjectNode root;
    private final List<NodeInfo> nodes;
    private final Map<String, NodeInfo> nodeMap;
    private final List<Edge> edges;
    private final List<QuestionInfo> questions;
    private final List<EvalItem> evalSet;
    private final List<PaperQuestionInfo> paperQuestions;
    private final List<String> allTypes;
    private final Map<String, List<String>> errorTypes;
    private final ObjectNode probes;
    private final ObjectNode intros;
    private final ObjectNode tips;
    private final ObjectNode teach;

    @Autowired
    public KnowledgeService(ObjectMapper mapper) {
        this.mapper = mapper;
        this.root = readObject("data/knowledge.json");
        JsonNode papersRoot = readTree("data/papers.json");

        List<NodeInfo> nodeList = new ArrayList<>();
        for (JsonNode n : array(root.get("nodes"))) {
            List<String> kw = new ArrayList<>();
            for (JsonNode k : array(n.get("kw"))) {
                if (k.isTextual()) {
                    kw.add(k.asText());
                }
            }
            nodeList.add(new NodeInfo(
                    text(n, "id"),
                    text(n, "label"),
                    text(n, "level"),
                    text(n, "book"),
                    text(n, "chapter"),
                    text(n, "code"),
                    text(n, "prereq"),
                    List.copyOf(kw),
                    n.hasNonNull("m") && n.get("m").isNumber() ? n.get("m").asInt() : null,
                    text(n, "chKey")));
        }
        this.nodes = List.copyOf(nodeList);
        Map<String, NodeInfo> map = new LinkedHashMap<>();
        for (NodeInfo n : nodes) {
            map.put(n.id(), n);
        }
        this.nodeMap = Collections.unmodifiableMap(map);

        List<Edge> edgeList = new ArrayList<>();
        for (JsonNode e : array(root.get("edges"))) {
            if (e.isArray() && e.size() >= 2) {
                edgeList.add(new Edge(textAt(e, 0), textAt(e, 1), e.size() > 2 ? e.get(2).asInt(0) : 0));
            }
        }
        this.edges = List.copyOf(edgeList);

        List<QuestionInfo> questionList = new ArrayList<>();
        for (JsonNode q : array(root.get("questions"))) {
            Map<String, String> why = new LinkedHashMap<>();
            if (q.has("why") && q.get("why").isObject()) {
                q.get("why").fields().forEachRemaining(e -> why.put(e.getKey(), e.getValue().asText("")));
            }
            questionList.add(new QuestionInfo(
                    text(q, "id"),
                    text(q, "nodeId"),
                    text(q, "errorType"),
                    text(q, "stem"),
                    optionsOf(q.get("options")),
                    text(q, "answer"),
                    why,
                    stringList(q.get("steps"))));
        }
        this.questions = List.copyOf(questionList);

        List<EvalItem> evalList = new ArrayList<>();
        for (JsonNode e : array(root.get("evalSet"))) {
            evalList.add(new EvalItem(text(e, "q"), text(e, "node")));
        }
        this.evalSet = List.copyOf(evalList);

        List<PaperQuestionInfo> paperQ = new ArrayList<>();
        for (JsonNode p : array(papersRoot.get("papers"))) {
            int year = p.hasNonNull("year") && p.get("year").isNumber() ? p.get("year").asInt() : 0;
            String source = year + " 年结构卷";
            for (String section : List.of("choice", "big")) {
                for (JsonNode q : array(p.get(section))) {
                    JsonNode baby = q.get("baby");
                    paperQ.add(new PaperQuestionInfo(
                            year,
                            source,
                            text(q, "stem"),
                            optionsOf(q.get("options")),
                            text(q, "answer"),
                            stringList(q.get("steps")),
                            baby != null && baby.isObject() ? stringList(baby.get("steps")) : List.of(),
                            baby != null && baby.isObject() ? text(baby, "trap") : ""));
                }
            }
        }
        this.paperQuestions = List.copyOf(paperQ);

        List<String> types = stringList(root.get("allTypes"));
        this.allTypes = List.copyOf(types);

        Map<String, List<String>> errorMap = new LinkedHashMap<>();
        if (root.has("errorTypes") && root.get("errorTypes").isObject()) {
            root.get("errorTypes").fields().forEachRemaining(e ->
                    errorMap.put(e.getKey(), stringList(e.getValue())));
        }
        this.errorTypes = Collections.unmodifiableMap(errorMap);

        this.probes = objectOrEmpty(root.get("probes"));
        this.intros = objectOrEmpty(root.get("intros"));
        this.tips = objectOrEmpty(root.get("tips"));
        this.teach = objectOrEmpty(root.get("teach"));
    }

    private ObjectNode readObject(String path) {
        JsonNode n = readTree(path);
        if (!n.isObject()) {
            throw new IllegalStateException(path + " 不是 JSON 对象");
        }
        return (ObjectNode) n;
    }

    private JsonNode readTree(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return mapper.readTree(in);
        } catch (IOException e) {
            throw new IllegalStateException("读取数据文件失败: " + path, e);
        }
    }

    private static Iterable<JsonNode> array(JsonNode n) {
        if (n != null && n.isArray()) {
            return n;
        }
        return List.of();
    }

    private static String text(JsonNode n, String field) {
        if (n == null || !n.has(field) || n.get(field).isNull()) {
            return "";
        }
        JsonNode v = n.get(field);
        return v.isValueNode() ? v.asText() : v.toString();
    }

    private static String textAt(JsonNode arr, int idx) {
        if (arr == null || idx >= arr.size() || arr.get(idx).isNull()) {
            return "";
        }
        return arr.get(idx).isValueNode() ? arr.get(idx).asText() : arr.get(idx).toString();
    }

    private static List<String> stringList(JsonNode n) {
        if (n == null || !n.isArray()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (JsonNode x : n) {
            out.add(x.isNull() ? "" : x.asText(""));
        }
        return List.copyOf(out);
    }

    private static List<Option> optionsOf(JsonNode n) {
        if (n == null || !n.isArray()) {
            return List.of();
        }
        List<Option> out = new ArrayList<>();
        for (JsonNode o : n) {
            out.add(new Option(text(o, "k"), text(o, "t")));
        }
        return List.copyOf(out);
    }

    private static ObjectNode objectOrEmpty(JsonNode n) {
        if (n != null && n.isObject()) {
            return (ObjectNode) n;
        }
        return JsonNodeFactoryHolder.OBJECTS.objectNode();
    }

    /** 延迟创建，避免静态初始化顺序问题。 */
    private static final class JsonNodeFactoryHolder {
        static final com.fasterxml.jackson.databind.node.JsonNodeFactory OBJECTS =
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance;
    }

    public NodeInfo node(String id) {
        return id == null ? null : nodeMap.get(id);
    }

    public boolean hasNode(String id) {
        return id != null && nodeMap.containsKey(id);
    }

    public List<NodeInfo> nodes() {
        return nodes;
    }

    public Map<String, NodeInfo> nodeMap() {
        return nodeMap;
    }

    public List<Edge> edges() {
        return edges;
    }

    public int edgeCount() {
        return edges.size();
    }

    public List<QuestionInfo> questions() {
        return questions;
    }

    public List<EvalItem> evalSet() {
        return evalSet;
    }

    public List<PaperQuestionInfo> paperQuestions() {
        return paperQuestions;
    }

    public List<String> allTypes() {
        return allTypes;
    }

    public List<String> errorTypesForLevel(String level) {
        return errorTypes.getOrDefault(level, allTypes);
    }

    public ObjectNode rawRoot() {
        return root;
    }

    public JsonNode probeFor(String nodeId) {
        if (nodeId == null) {
            return null;
        }
        JsonNode p = probes.get(nodeId);
        return p != null && p.isObject() ? p : null;
    }

    /** 对应旧版 introFor()：优先使用数据里的 intros，缺失时按旧模板补全。 */
    public JsonNode introFor(String nodeId) {
        if (nodeId == null) {
            return null;
        }
        JsonNode intro = intros.get(nodeId);
        if (intro != null && intro.isObject()) {
            return intro;
        }
        NodeInfo n = node(nodeId);
        if (n == null) {
            return null;
        }
        NodeInfo pre = node(n.prereq());
        String one = n.label() + "（" + n.book() + " " + n.code() + "）是「" + n.chapter() + "」这一章的一个节点。"
                + (pre != null ? "它建立在「" + pre.label() + "」之上。" : "它是这条主线的起点，没有前置。");
        ObjectNode out = mapper.createObjectNode();
        out.put("brief", true);
        out.put("one", one);
        ArrayNode pts = out.putArray("pts");
        pts.add("先确认前置「" + (pre != null ? pre.label() : "无") + "」是通的，再攻这一节。");
        pts.add("这一节的题只要卡住，多半是定义里的某个条件没验，而不是算错。");
        out.put("trap", "别用结论代条件：先把这一节的定义式写出来，再动笔。");
        return out;
    }

    /** 对应旧版 tipsOf()。 */
    public List<String> tipsOf(String nodeId) {
        JsonNode t = nodeId == null ? null : tips.get(nodeId);
        if (t != null && t.isArray()) {
            return stringList(t);
        }
        return DEFAULT_TIPS;
    }

    public JsonNode teachFor(String nodeId) {
        JsonNode t = nodeId == null ? null : teach.get(nodeId);
        return t != null ? t : mapper.createArrayNode();
    }

    public List<QuestionInfo> questionsForNode(String nodeId) {
        if (nodeId == null) {
            return List.of();
        }
        List<QuestionInfo> out = new ArrayList<>();
        for (QuestionInfo q : questions) {
            if (nodeId.equals(q.nodeId())) {
                out.add(q);
            }
        }
        return out;
    }

    /** 对应旧版 questionsForAncestors()：包含自身 + 所有前置。 */
    public List<QuestionInfo> questionsForAncestors(String nodeId) {
        Set<String> ids = new LinkedHashSet<>();
        ids.add(nodeId);
        for (NodeInfo a : ancestorsOf(nodeId)) {
            ids.add(a.id());
        }
        List<QuestionInfo> out = new ArrayList<>();
        for (QuestionInfo q : questions) {
            if (ids.contains(q.nodeId())) {
                out.add(q);
            }
        }
        return out;
    }

    /** 对应旧版 ancestorsOf()：从直接前置开始，最多 limit 个。 */
    public List<NodeInfo> ancestorsOf(String nodeId) {
        return ancestorsOf(nodeId, 20);
    }

    public List<NodeInfo> ancestorsOf(String nodeId, int limit) {
        List<NodeInfo> out = new ArrayList<>();
        NodeInfo cur = node(nodeId);
        String next = cur == null ? null : cur.prereq();
        int guard = 0;
        while (next != null && !next.isEmpty() && nodeMap.containsKey(next) && guard++ < limit) {
            NodeInfo n = nodeMap.get(next);
            out.add(n);
            next = n.prereq();
        }
        return out;
    }

    /** 对应旧版 depthOf()：顶层前置深度，根为 0。 */
    public int depthOf(String id, Map<String, Integer> memo) {
        Integer cached = memo.get(id);
        if (cached != null) {
            return cached;
        }
        NodeInfo n = node(id);
        int depth;
        if (n == null || n.prereq() == null || n.prereq().isEmpty() || !nodeMap.containsKey(n.prereq())) {
            depth = 0;
        } else {
            depth = depthOf(n.prereq(), memo) + 1;
        }
        memo.put(id, depth);
        return depth;
    }

    public int degree(String id) {
        int d = 0;
        for (Edge e : edges) {
            if (e.from().equals(id) || e.to().equals(id)) {
                d++;
            }
        }
        return d;
    }
}
