package com.dongjian.knowledge;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 旧版 recall v2（web/lib/legacy/data.js）的逐条移植：
 * base = 标题命中 + 关键词 + 同义词（素材信号，×0.5）
 * sig  = 符号/结构特征（题型信号，权重 1.0）
 * damp = 题型排斥降权
 * scoreNode = round((base*0.5 + signal) * damp, 3)
 */
@Service
public class RecallService {

    private static final Map<String, List<String>> NODE_SYN = new LinkedHashMap<>();
    private static final List<Rule> SIGNAL = new ArrayList<>();
    private static final List<Rule> DAMP = new ArrayList<>();

    static {
        NODE_SYN.put("func-prop", List.of("奇偶性", "奇函数", "偶函数", "单调性", "定义域", "值域"));
        NODE_SYN.put("exp-log", List.of("指数函数", "对数函数", "换底", "e^x", "lnx", "log2"));
        NODE_SYN.put("trig", List.of("三角函数", "正弦", "余弦", "正切", "诱导公式", "和差化积", "弧度"));
        NODE_SYN.put("seq", List.of("等差数列", "等比数列", "通项", "前n项", "求和公式", "递推"));
        NODE_SYN.put("der-con", List.of("平均变化率", "瞬时变化率", "割线", "切线斜率", "几何意义"));
        NODE_SYN.put("der-calc", List.of("求导公式", "乘积法则", "商法则", "链式法则", "复合函数求导"));
        NODE_SYN.put("der-app", List.of("单调区间", "递增区间", "递减区间", "极值", "极大值", "极小值", "最值"));
        NODE_SYN.put("func-zero", List.of("零点", "二分法", "根的个数", "实根", "几个根", "方程的解", "交点个数", "零点存在定理"));
        NODE_SYN.put("ineq-proof", List.of("恒成立", "放缩", "作差法", "辅助函数", "不等式证明"));
        NODE_SYN.put("limit", List.of("极限", "趋于", "趋近", "无穷小", "夹逼", "未定式"));
        NODE_SYN.put("continuous", List.of("连续", "间断点", "可去间断", "跳跃间断", "左连续", "右连续"));
        NODE_SYN.put("der-def", List.of("定义求导", "用定义", "差商", "可导", "左导数", "右导数"));
        NODE_SYN.put("der-rule", List.of("求导法则", "四则运算", "高阶导数", "隐函数求导", "反函数求导"));
        NODE_SYN.put("mvt", List.of("罗尔", "拉格朗日", "柯西中值", "中值定理", "三个条件"));
        NODE_SYN.put("lhopital", List.of("洛必达", "洛毕达", "罗必塔", "上下求导", "循环论证"));
        NODE_SYN.put("taylor", List.of("泰勒", "麦克劳林", "展开式", "皮亚诺", "拉格朗日余项"));
        NODE_SYN.put("indef-int", List.of("不定积分", "原函数", "凑微分", "换元积分", "分部积分"));
        NODE_SYN.put("def-int", List.of("定积分", "黎曼和", "积分上限", "曲边梯形", "分割求和"));
        NODE_SYN.put("ftc", List.of("基本定理", "牛顿-莱布尼茨", "牛顿莱布尼茨", "变上限积分", "积分求导"));

        SIGNAL.add(rule("∫", Map.of("indef-int", 2.6, "def-int", 2.4, "ftc", 0.8)));
        SIGNAL.add(rule("lim|极限|趋近|趋于", Map.of("limit", 3.2, "lhopital", 0.6)));
        SIGNAL.add(rule("洛必达|洛毕达|罗必塔", Map.of("lhopital", 3.4, "mvt", 0.8, "limit", 0.5)));
        SIGNAL.add(rule("罗尔|拉格朗日|柯西中值|中值", Map.of("mvt", 3.4, "lhopital", 0.6)));
        SIGNAL.add(rule("泰勒|麦克劳林|展开式", Map.of("taylor", 3.4, "mvt", 0.5)));
        SIGNAL.add(rule("导数定义|用定义|定义求导|差商|Δy", Map.of("der-def", 3.0, "der-con", 1.2)));
        SIGNAL.add(rule("单调(递增|递减)?区间|递增区间|递减区间|极值|极大值|极小值|最值", Map.of("der-app", 2.8, "der-calc", 0.8)));
        SIGNAL.add(rule("零点|二分法|根的个数|实根|几个根|方程.{0,6}根", Map.of("func-zero", 3.0, "der-app", 0.6)));
        SIGNAL.add(rule("恒成立|放缩|不等式证明|作差", Map.of("ineq-proof", 3.0)));
        SIGNAL.add(rule("连续|间断", Map.of("continuous", 3.0, "limit", 0.6)));
        SIGNAL.add(rule("基本定理|牛顿|变上限积分", Map.of("ftc", 3.2, "def-int", 0.8)));
        SIGNAL.add(rule("定积分|黎曼和|曲边梯形", Map.of("def-int", 3.0, "ftc", 0.6)));
        SIGNAL.add(rule("不定积分|原函数|凑微分|分部积分", Map.of("indef-int", 3.0)));
        SIGNAL.add(rule("数列|等差|等比|通项", Map.of("seq", 2.6)));
        SIGNAL.add(rule("奇偶|奇函数|偶函数|定义域|值域", Map.of("func-prop", 2.6)));
        SIGNAL.add(rule("指数|对数|e\\^x|ln|log", Map.of("exp-log", 1.4)));
        SIGNAL.add(rule("三角函数|正弦|余弦|正切|诱导公式|sin|cos|tan", Map.of("trig", 1.4)));
        SIGNAL.add(rule("隐函数|高阶导数|反函数求导|四则运算", Map.of("der-rule", 2.8)));
        SIGNAL.add(rule("求导|导数", Map.of("der-calc", 1.2, "der-def", 0.6)));

        DAMP.add(rule("∫", Map.of("trig", 0.45, "exp-log", 0.55, "func-prop", 0.5, "seq", 0.5, "continuous", 0.6)));
        DAMP.add(rule("lim|极限", Map.of("exp-log", 0.55, "trig", 0.55, "func-prop", 0.55, "seq", 0.75)));
        DAMP.add(rule("数列", Map.of("limit", 0.9)));
        DAMP.add(rule("定义求导|用定义", Map.of("der-calc", 0.6)));
    }

    private record Rule(Pattern pattern, Map<String, Double> weights) {
    }

    private record Scored(String id, double score) {
    }

    private static Rule rule(String regex, Map<String, Double> weights) {
        return new Rule(Pattern.compile(regex), weights);
    }

    private final KnowledgeService knowledge;

    public RecallService(KnowledgeService knowledge) {
        this.knowledge = knowledge;
    }

    public static String norm2(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }

    public double baseScore(String t, NodeInfo n) {
        double s = 0;
        String lbl = norm2(n.label());
        if (!lbl.isEmpty() && t.contains(lbl)) {
            s += 3.0;
        }
        for (String k : n.kw()) {
            boolean weak = k.startsWith("#");
            String kk = norm2(weak ? k.substring(1) : k);
            if (!kk.isEmpty() && t.contains(kk)) {
                s += (1 + kk.length() / 8.0) * (weak ? 0.45 : 1);
            }
        }
        for (String k : NODE_SYN.getOrDefault(n.id(), List.of())) {
            String kk = norm2(k);
            if (!kk.isEmpty() && t.contains(kk)) {
                s += 1 + kk.length() / 10.0;
            }
        }
        return s;
    }

    public double signalScore(String t, String id) {
        double s = 0;
        for (Rule r : SIGNAL) {
            Double w = r.weights().get(id);
            if (w != null && r.pattern().matcher(t).find()) {
                s += w;
            }
        }
        return s;
    }

    public double dampFactor(String t, String id) {
        double f = 1;
        for (Rule r : DAMP) {
            Double w = r.weights().get(id);
            if (w != null && r.pattern().matcher(t).find()) {
                f *= w;
            }
        }
        return f;
    }

    public double scoreNode(String text, NodeInfo n) {
        String t = norm2(text);
        double v = (baseScore(t, n) * 0.5 + signalScore(t, n.id())) * dampFactor(t, n.id());
        return Math.round(v * 1000) / 1000.0;
    }

    /** 可解释检索：返回这个候选命中的标题、关键词、同义词，用于 RAG trace 展示。 */
    public List<String> matchedTerms(String text, NodeInfo n) {
        String t = norm2(text);
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String lbl = norm2(n.label());
        if (!lbl.isEmpty() && t.contains(lbl)) {
            out.add("标题:「" + n.label() + "」");
        }
        for (String k : n.kw()) {
            boolean weak = k.startsWith("#");
            String raw = weak ? k.substring(1) : k;
            String kk = norm2(raw);
            if (!kk.isEmpty() && t.contains(kk)) {
                out.add((weak ? "弱关键词:" : "关键词:") + raw);
            }
        }
        for (String k : NODE_SYN.getOrDefault(n.id(), List.of())) {
            String kk = norm2(k);
            if (!kk.isEmpty() && t.contains(kk)) {
                out.add("同义词:" + k);
            }
        }
        List<String> result = new ArrayList<>(out);
        return result.size() <= 6 ? result : result.subList(0, 6);
    }

    /** 对应旧版 recallCandidates()：分数 > 0 降序前 k；不足 k 用度数补齐。 */
    public List<String> recallCandidates(String text, int k) {
        int limit = k > 0 ? k : 10;
        List<Scored> scored = new ArrayList<>();
        for (NodeInfo n : knowledge.nodes()) {
            double s = scoreNode(text, n);
            if (s > 0) {
                scored.add(new Scored(n.id(), s));
            }
        }
        scored.sort((a, b) -> Double.compare(b.score(), a.score()));
        List<String> out = new ArrayList<>();
        for (int i = 0; i < scored.size() && out.size() < limit; i++) {
            out.add(scored.get(i).id());
        }
        if (out.size() < limit) {
            List<NodeInfo> byDeg = new ArrayList<>(knowledge.nodes());
            byDeg.sort(Comparator.comparingInt((NodeInfo n) -> knowledge.degree(n.id())).reversed());
            for (NodeInfo n : byDeg) {
                if (out.size() >= limit) {
                    break;
                }
                if (!out.contains(n.id())) {
                    out.add(n.id());
                }
            }
        }
        return out;
    }

    /** 对应旧版 buildCandidates()（web/lib/server/legacy.ts）。 */
    public List<Candidate> buildCandidates(String text, int limit) {
        List<String> ids = recallCandidates(text, limit);
        List<Candidate> out = new ArrayList<>(ids.size());
        for (String id : ids) {
            NodeInfo n = knowledge.node(id);
            JsonNode intro = knowledge.introFor(id);
            double raw = n == null ? 0 : scoreNode(text, n);
            double score = Math.round(raw * 100) / 100.0;
            out.add(new Candidate(
                    id,
                    n != null ? n.label() : id,
                    n != null ? n.code() : "",
                    n != null ? n.level() : "uni",
                    n != null && n.prereq() != null ? n.prereq() : "",
                    score,
                    n != null && "sen".equals(n.level()) ? "高中" : "大学",
                    intro != null && intro.hasNonNull("one") ? intro.get("one").asText("") : "",
                    knowledge.tipsOf(id)));
        }
        return out;
    }

    /** 对应旧版 citationsFor()。 */
    public Citations citationsFor(String nodeId) {
        NodeInfo n = knowledge.node(nodeId);
        JsonNode intro = knowledge.introFor(nodeId);
        List<String> pts = new ArrayList<>();
        if (intro != null && intro.has("pts") && intro.get("pts").isArray()) {
            for (JsonNode p : intro.get("pts")) {
                pts.add(p.asText(""));
            }
        }
        return new Citations(
                nodeId,
                n != null ? n.label() : nodeId,
                n != null ? n.code() : "",
                n != null ? n.book() : "",
                n != null ? n.chapter() : "",
                intro != null && intro.hasNonNull("one") ? intro.get("one").asText("") : "",
                List.copyOf(pts),
                intro != null && intro.hasNonNull("trap") ? intro.get("trap").asText("") : "",
                knowledge.tipsOf(nodeId));
    }

    /** 对应旧版 diagnoseLocal()。 */
    public LocalDiagnosis diagnoseLocal(String text) {
        List<String> cands = recallCandidates(text, 10);
        NodeInfo best = null;
        double bestScore = -1;
        for (String id : cands) {
            NodeInfo n = knowledge.node(id);
            if (n == null) {
                continue;
            }
            double s = scoreNode(text, n);
            if (s > bestScore) {
                bestScore = s;
                best = n;
            }
        }
        if (best == null) {
            best = knowledge.node("limit");
        }
        if (best == null) {
            return new LocalDiagnosis("limit", "概念混淆", 0.58, "请先回到极限的定义式。");
        }

        String err = "概念混淆";
        if ("lhopital".equals(best.id()) || "mvt".equals(best.id())) {
            err = "条件遗漏";
        } else if ("limit".equals(best.id())) {
            err = "极限判错";
        } else if ("der-def".equals(best.id())) {
            err = "概念混淆";
        } else if ("der-app".equals(best.id())) {
            err = "分类讨论不全";
        }

        Map<String, String> diag = new LinkedHashMap<>();
        diag.put("der-def", "你把导函数直接代值，等于跳过了定义里的极限过程。定义题必须写出 Δy/Δx 再取极限，不能先求导再代。");
        diag.put("lhopital", "用洛必达之前没验证条件，而且 (sinx)′ = cosx 本身就依赖这个极限，构成循环论证。");
        diag.put("der-app", "导数算对了，错在解不等式：x² > 1 有两个分支，你只写了一支。");
        diag.put("mvt", "中值定理的三个前提缺一不可，少一条结论就不成立。");
        diag.put("limit", "极限的存在性没判清楚就往下算，后面全部作废。");

        String diagnosis = diag.getOrDefault(best.id(),
                "这道题卡在「" + best.label() + "」（" + best.code() + "）。先把这一节的基本形式过一遍，再做一道同类变式。");
        if (!knowledge.allTypes().contains(err)) {
            err = "概念混淆";
        }
        double confidence = Math.min(0.93, 0.58 + Math.max(0, bestScore) * 0.06);
        return new LocalDiagnosis(best.id(), err, confidence, diagnosis);
    }

    /** 对应旧版 probeFor()。 */
    public JsonNode probeFor(String nodeId) {
        return knowledge.probeFor(nodeId);
    }
}
