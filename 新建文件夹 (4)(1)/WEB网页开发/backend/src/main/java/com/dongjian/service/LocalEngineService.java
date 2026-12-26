package com.dongjian.service;

import com.dongjian.knowledge.Candidate;
import com.dongjian.knowledge.KnowledgeService;
import com.dongjian.knowledge.LocalDiagnosis;
import com.dongjian.knowledge.NodeInfo;
import com.dongjian.knowledge.Option;
import com.dongjian.knowledge.PaperQuestionInfo;
import com.dongjian.knowledge.PlanResult;
import com.dongjian.knowledge.PlanStep;
import com.dongjian.knowledge.PlannerService;
import com.dongjian.knowledge.QuestionInfo;
import com.dongjian.knowledge.RecallService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 学伴本地引擎，逐条移植 web/app/api/chat/route.ts 的 localAnswer 及辅助函数：
 * 补课路线 / 题库与试卷命中 / 常见极限规则 / 出题 / 只给提示 / 概念讲解 / 证据计数。
 */
@Service
public class LocalEngineService {

    private static final Pattern GENERIC_1 = Pattern.compile(
            "^(怎么办|为什么|不会|不懂|然后呢|嗯+|哦+|好|好的|谢谢|行|可以|出题|再来|来一道|提示|讲讲|说说)[？?。.!！]*$");
    private static final Pattern GENERIC_2 = Pattern.compile("^(这题|这道题|怎么算|怎么做|怎么解|求过程|给个过程)");
    private static final Pattern WANTS_PLAN = Pattern.compile("补课|路线|计划|先补|顺序");
    private static final Pattern WANTS_QUESTION = Pattern.compile("出题|检验题|变式|来一道|再出一|练习");
    private static final Pattern WANTS_HINT = Pattern.compile("提示|别给答案|先别给|只给|怎么想|没思路|不会|不懂|卡住");
    private static final Pattern WANTS_EXPLAIN = Pattern.compile("讲|是什么|定义|概念|为什么|怎么理解|怎么想");
    private static final Pattern LIMIT_EXTRACT = Pattern.compile("lim\\s*\\([^)]*\\)[^\\n。？?=]*",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern LIMIT_LIKE = Pattern.compile("lim\\s*\\(|∫|\\\\int");

    private static final Pattern RE_EXP = Pattern.compile("^lim\\(x→0\\)\\(?e([a-z0-9.]*)x-1\\)?/x$");
    private static final Pattern RE_SIN = Pattern.compile("^lim\\(x→0\\)sin\\(?([a-z0-9.]*)x\\)?/x$");
    private static final Pattern RE_TAN = Pattern.compile("^lim\\(x→0\\)tan\\(?([a-z0-9.]*)x\\)?/x$");
    private static final Pattern RE_LN = Pattern.compile("^lim\\(x→0\\)ln\\(1\\+([a-z0-9.]+)x\\)/x$");
    private static final Pattern RE_E_INF = Pattern.compile("^lim\\(x→∞\\)\\(1\\+([a-z0-9.]+)/x\\)x$");
    private static final Pattern RE_E_ZERO = Pattern.compile("^lim\\(x→0\\)\\(1\\+([a-z0-9.]+)x\\)1/x$");
    private static final Pattern RE_COS = Pattern.compile("^lim\\(x→0\\)\\(1-cos\\(?([a-z0-9.]*)x\\)?\\)/x2$");

    private static final Map<Character, Character> SUPER = Map.ofEntries(
            Map.entry('⁰', '0'), Map.entry('¹', '1'), Map.entry('²', '2'), Map.entry('³', '3'),
            Map.entry('⁴', '4'), Map.entry('⁵', '5'), Map.entry('⁶', '6'), Map.entry('⁷', '7'),
            Map.entry('⁸', '8'), Map.entry('⁹', '9'), Map.entry('ˣ', 'x'), Map.entry('ⁿ', 'n'));

    private final KnowledgeService knowledge;
    private final RecallService recall;
    private final PlannerService planner;

    public LocalEngineService(KnowledgeService knowledge, RecallService recall, PlannerService planner) {
        this.knowledge = knowledge;
        this.recall = recall;
        this.planner = planner;
    }

    private record KnownSolution(String title, String answer, List<String> steps, String trap, String source) {
    }

    // ─────────────────────────── 补课路线 ───────────────────────────

    public String localPlanAnswer(ChatState state) {
        ChatState st = state == null ? ChatState.empty() : state;
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        for (ChatState.Issue issue : st.issues()) {
            ids.add(issue.nodeId());
        }
        List<String> pend = new ArrayList<>();
        for (String id : ids) {
            if (knowledge.hasNode(id) && st.evidenceOf(id).ok() < 2) {
                pend.add(id);
            }
        }
        if (pend.isEmpty()) {
            return "错题本里还没有待修复的断点。先在诊断台做一道题，或到题库答错一道，我再按前置闭包排最短补课链。";
        }
        PlanResult outcome = planner.buildPlan(pend, new com.dongjian.knowledge.PlanHooks() {
            @Override
            public int masteryOf(String id) {
                ChatState.Evidence e = st.evidence().get(id);
                if (e != null && e.n() > 0) {
                    return Math.min(100, (int) Math.round((e.ok() / (double) Math.max(2, e.n())) * 100));
                }
                NodeInfo n = knowledge.node(id);
                return n != null && n.m() != null ? n.m() : 60;
            }

            @Override
            public com.dongjian.knowledge.PlanHooks.Evidence evidenceOf(String id) {
                ChatState.Evidence e = st.evidenceOf(id);
                return new com.dongjian.knowledge.PlanHooks.Evidence(e.ok(), e.n());
            }
        }, 6);
        List<String> lines = new ArrayList<>();
        lines.add("（本地引擎）按你错题本里的 " + pend.size() + " 个待修复节点，补课链这样排：");
        lines.add("");
        for (PlanStep s : outcome.steps()) {
            lines.add(s.order() + ". " + s.code() + " " + s.label() + " —— " + s.why());
        }
        lines.add("");
        lines.add("顺序由前置闭包 + 拓扑深度算出，不经过模型；模型只负责解释。");
        return String.join("\n", lines);
    }

    // ─────────────────────────── 本地学伴主流程 ───────────────────────────

    public String localAnswer(String question, String work, ChatState state, String nodeId,
                              List<ChatMessage> messages) {
        ChatState st = state == null ? ChatState.empty() : state;
        String u = "";
        if (messages != null) {
            for (int i = messages.size() - 1; i >= 0; i--) {
                ChatMessage m = messages.get(i);
                if (m != null && "user".equals(m.role())) {
                    u = m.content() == null ? "" : m.content().strip();
                    break;
                }
            }
        }
        String contextText = "";
        if (question != null && !question.isEmpty() && work != null && !work.isEmpty()) {
            contextText = question + "\n" + work;
        } else if (question != null && !question.isEmpty()) {
            contextText = question;
        } else if (work != null && !work.isEmpty()) {
            contextText = work;
        }
        contextText = contextText.strip();

        boolean generic = u.isEmpty() || u.length() <= 2
                || GENERIC_1.matcher(u).find() || GENERIC_2.matcher(u).find();
        boolean wantsPlan = WANTS_PLAN.matcher(u).find();
        boolean wantsQuestion = WANTS_QUESTION.matcher(u).find();
        boolean wantsHint = WANTS_HINT.matcher(u).find();
        boolean wantsExplain = WANTS_EXPLAIN.matcher(u).find();

        /* 补课路线不依赖具体节点，先处理 */
        if (wantsPlan) {
            return localPlanAnswer(st);
        }

        /* 用户贴了一道题：先查本地题库/规则模板；命中就直接给答案与步骤 */
        String problemText = extractLimit(u) != null ? extractLimit(u) : u;
        KnownSolution known = findKnownSolution(problemText);
        if (known == null && generic && !contextText.isEmpty()) {
            String ctxProblem = extractLimit(contextText) != null ? extractLimit(contextText) : contextText;
            known = findKnownSolution(ctxProblem);
        }
        if (known != null) {
            return formatKnownSolution(known);
        }
        KnownSolution ruleSolved = ruleLimitSolution(problemText);
        if (ruleSolved == null && generic && !contextText.isEmpty()) {
            ruleSolved = ruleLimitSolution(contextText);
        }
        if (ruleSolved != null) {
            return formatKnownSolution(ruleSolved);
        }
        if (LIMIT_LIKE.matcher(u).find() || (u.contains("=") && u.length() > 8)) {
            return String.join("\n",
                    "（本地引擎）这道题没有命中本地题库/规则模板。",
                    "当前服务没有配置可用的模型 Key；本地引擎只覆盖常见极限形式与题库里的题目，对任意新题给出可靠的逐步解答需要接入真实模型。",
                    "可以：① 在 web/.env.local 配置 DeepSeek / 通义 / OpenAI 等任意一个 Key 后重试；② 到「诊断台」贴题获取候选知识点与诊断思路；③ 换成题库/试卷里的题，我可以直接给出步骤。");
        }

        /* 先看用户这一句到底在问哪个知识点；只有没有明确指向时才回到当前聚焦节点 */
        String targetId = null;
        if (!u.isEmpty() && !generic) {
            List<Candidate> fromUser = recall.buildCandidates(u, 3);
            if (!fromUser.isEmpty() && fromUser.get(0).score() >= 1.5) {
                targetId = fromUser.get(0).id();
            }
        }
        if (targetId == null && nodeId != null && knowledge.hasNode(nodeId)) {
            targetId = nodeId;
        }
        if (targetId == null && !contextText.isEmpty()) {
            try {
                targetId = recall.diagnoseLocal(contextText).nodeId();
            } catch (RuntimeException ignored) {
                // ignore
            }
        }
        if (targetId == null) {
            if (wantsQuestion) {
                return "想练哪个知识点？告诉我名字（比如“导数定义”“洛必达”“定积分”），或者先贴一道题，我再出检验题。";
            }
            return "把题目贴进来，或在地图里点一个知识点，我按你卡住的那一节讲。";
        }

        NodeInfo node = knowledge.node(targetId);
        JsonNode intro = knowledge.introFor(targetId);
        List<String> tips = knowledge.tipsOf(targetId);
        ChatState.Evidence evidence = st.evidenceOf(targetId);
        LocalDiagnosis localFromContext = contextText.isEmpty() ? null : recall.diagnoseLocal(contextText);
        LocalDiagnosis localFromUser = !generic ? recall.diagnoseLocal(u) : null;
        String code = node != null ? node.code() : "";
        String label = node != null ? node.label() : targetId;
        List<String> introPts = intro != null && intro.has("pts") && intro.get("pts").isArray()
                ? textList(intro.get("pts")) : List.of();
        String introOne = intro != null && intro.hasNonNull("one") ? intro.get("one").asText("") : "";
        String introTrap = intro != null && intro.hasNonNull("trap") ? intro.get("trap").asText("") : "";

        /* 2. 出一道检验题（不暴露答案） */
        if (wantsQuestion && node != null) {
            List<QuestionInfo> own = knowledge.questionsForNode(targetId);
            List<QuestionInfo> pool = !own.isEmpty() ? own : knowledge.questionsForAncestors(targetId);
            if (pool.isEmpty()) {
                return "「" + node.code() + " " + node.label() + "」这里暂时没有可用的本地题；可以到题库按知识点筛选，或先贴一道题。";
            }
            QuestionInfo q = pool.get(0);
            List<String> lines = new ArrayList<>();
            lines.add("（本地引擎）来一道检验「" + node.code() + " " + node.label() + "」的题，先不给答案：");
            lines.add("");
            lines.add(q.stem());
            lines.add("");
            for (Option o : q.options()) {
                lines.add(o.k() + ". " + o.t());
            }
            lines.add("");
            lines.add("先写一步过程，再把你的选项或卡住的地方发给我。");
            return String.join("\n", lines);
        }

        /* 3. 只给提示 */
        if (wantsHint) {
            String first = !introPts.isEmpty() && !introPts.get(0).isEmpty()
                    ? introPts.get(0)
                    : (!tips.isEmpty() && tips.get(0) != null && !tips.get(0).isEmpty()
                    ? tips.get(0) : "先回到定义式，把已知与所求分开写。");
            List<String> lines = new ArrayList<>();
            lines.add("（本地引擎 · 先不给答案）");
            lines.add("这题落在「" + code + " " + label + "」。");
            lines.add("先只走一步：" + first);
            if (tips.size() > 1 && tips.get(1) != null && !tips.get(1).isEmpty()) {
                lines.add("提醒：" + tips.get(1));
            }
            lines.add("你试着写下这一步，再告诉我卡在哪里。");
            lines.add("这一节的证据：" + evidence.ok() + "/" + evidence.n() + "。");
            return String.join("\n", lines);
        }

        /* 4. 讲概念 / 解释错因 / 兜底 */
        List<String> lines = new ArrayList<>();
        lines.add("（本地引擎）" + (!u.isEmpty() ? "你问的是" : "当前节点是") + "「" + code + " " + label + "」。");

        if (localFromUser != null && localFromUser.nodeId().equals(targetId)) {
            lines.add(localFromUser.diagnosis());
        } else if (localFromContext != null && localFromContext.nodeId().equals(targetId)) {
            lines.add(localFromContext.diagnosis());
        } else if (!introOne.isEmpty()) {
            lines.add(introOne);
        } else {
            lines.add("先把这一节的定义过一遍。");
        }

        if (wantsExplain || !generic) {
            lines.add("");
            lines.add("分几步看：");
            for (int i = 0; i < introPts.size() && i < 4; i++) {
                lines.add((i + 1) + ". " + introPts.get(i));
            }
            if (!introTrap.isEmpty()) {
                lines.add("");
                lines.add("最容易错：" + introTrap);
            }
        } else {
            String first = !introPts.isEmpty() ? introPts.get(0) : null;
            lines.add("");
            lines.add(first != null && !first.isEmpty() ? "先做这一步：" + first : "先把题干里的已知与所求分开写。");
            if (!introTrap.isEmpty()) {
                lines.add("最容易错：" + introTrap);
            }
        }
        if (!tips.isEmpty() && tips.get(0) != null && !tips.get(0).isEmpty()) {
            lines.add("");
            lines.add("做题时记住：" + tips.get(0));
        }
        lines.add("");
        lines.add("这一节的证据：" + evidence.ok() + "/" + evidence.n() + "。想验证一下，就说“出题”。");
        return String.join("\n", lines);
    }

    private static List<String> textList(JsonNode arr) {
        List<String> out = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            for (JsonNode n : arr) {
                out.add(n.asText(""));
            }
        }
        return out;
    }

    // ─────────────────────────── 数学文本归一 ───────────────────────────

    /** 对应旧版 flatMath()。 */
    public static String flatMath(String input) {
        String s = input == null ? "" : input.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            Character mapped = SUPER.get(ch);
            if (mapped != null) {
                sb.append(mapped);
            } else {
                switch (ch) {
                    case '（' -> sb.append('(');
                    case '）' -> sb.append(')');
                    case '−', '–' -> sb.append('-');
                    case '×', '·' -> sb.append('*');
                    case '÷' -> sb.append('/');
                    default -> sb.append(ch);
                }
            }
        }
        s = sb.toString();
        s = s.replaceAll("(?U)\\s+", "");
        s = s.replace("^", "").replace("{", "").replace("}", "");
        s = s.replaceFirst("^(请问|求|计算|解)", "");
        s = s.replaceFirst("[=？?。]+$", "");
        s = s.replaceFirst("[，,]+$", "");
        return s;
    }

    /** 对应旧版 extractLimit()。 */
    public static String extractLimit(String raw) {
        if (raw == null) {
            return null;
        }
        Matcher m = LIMIT_EXTRACT.matcher(raw);
        return m.find() ? m.group().trim() : null;
    }

    private static String answerWithOption(String answer, List<Option> options) {
        if (options == null || options.isEmpty()) {
            return answer;
        }
        for (Option o : options) {
            if (o.k().equals(answer)) {
                return answer + "（" + o.t() + "）";
            }
        }
        return answer;
    }

    /** 命中本地 85 道精选题或 8 套卷 120 题：直接返回原题的答案与分步解析。 */
    private KnownSolution findKnownSolution(String raw) {
        String flat = flatMath(raw);
        if (flat.length() < 4) {
            return null;
        }
        for (QuestionInfo q : knowledge.questions()) {
            String qf = flatMath(q.stem());
            if (qf.length() >= 4 && (flat.equals(qf) || flat.contains(qf))) {
                return new KnownSolution(q.stem(), answerWithOption(q.answer(), q.options()),
                        q.steps(), q.firstTrap(), "精选题库");
            }
        }
        for (PaperQuestionInfo p : knowledge.paperQuestions()) {
            String qf = flatMath(p.stem());
            if (qf.length() >= 4 && (flat.equals(qf) || flat.contains(qf))) {
                return new KnownSolution(p.stem(), answerWithOption(p.answer(), p.options()),
                        p.effectiveSteps(), p.babyTrap(), p.source());
            }
        }
        return null;
    }

    /** 对应旧版 ruleLimitSolution()：没有 Key 时也能把高频极限题型讲对。 */
    private KnownSolution ruleLimitSolution(String raw) {
        String expr = extractLimit(raw) != null ? extractLimit(raw) : (raw == null ? "" : raw);
        String flat = flatMath(expr);
        Matcher m;

        m = RE_EXP.matcher(flat);
        if (m.matches()) {
            String a = groupOrOne(m);
            return new KnownSolution(expr.strip(), a, List.of(
                    "先定型：x→0 时分子、分母都趋于 0，是 0/0 型。",
                    "令 u=" + (a.equals("1") ? "x" : a + "x") + "，u→0 时 e^u−1 ~ u。",
                    "原式 = lim (u)/x = " + a + "。"),
                    "e^u−1 ~ u 里的 u 是 ax 时，别忘了前面的系数 a。", "规则模板");
        }
        m = RE_SIN.matcher(flat);
        if (m.matches()) {
            String a = groupOrOne(m);
            if (a.equals("1")) {
                return new KnownSolution(expr.strip(), a,
                        List.of("重要极限：x→0 时 sin x / x → 1。", "所以极限为 1。"), null, "规则模板");
            }
            return new KnownSolution(expr.strip(), a, List.of(
                    "重要极限：u→0 时 sin u / u → 1。",
                    "把 ax 看成 u：sin(ax)/x = " + a + "·sin(ax)/(ax)。",
                    "所以极限为 " + a + "。"), null, "规则模板");
        }
        m = RE_TAN.matcher(flat);
        if (m.matches()) {
            String a = groupOrOne(m);
            if (a.equals("1")) {
                return new KnownSolution(expr.strip(), a,
                        List.of("u→0 时 tan u ~ u，且 lim(tan x)/x = 1。", "所以极限为 1。"), null, "规则模板");
            }
            return new KnownSolution(expr.strip(), a, List.of(
                    "u→0 时 tan u ~ u。",
                    "tan(ax)/x ~ (ax)/x。",
                    "所以极限为 " + a + "。"), null, "规则模板");
        }
        m = RE_LN.matcher(flat);
        if (m.matches()) {
            String a = m.group(1);
            return new KnownSolution(expr.strip(), a, List.of(
                    "u→0 时 ln(1+u) ~ u。",
                    "令 u=" + a + "x，ln(1+" + a + "x)/x ~ (" + a + "x)/x。",
                    "所以极限为 " + a + "。"), null, "规则模板");
        }
        m = RE_E_INF.matcher(flat);
        if (m.matches()) {
            String a = m.group(1);
            return new KnownSolution(expr.strip(), "e^" + a, List.of(
                    "这是 1^∞ 型，不能直接写成 1。",
                    "用重要极限 lim(x→∞)(1+1/t)^t = e，或取对数。",
                    "取对数：ln y = x·ln(1+" + a + "/x) → " + a + "，所以 y → e^" + a + "。"),
                    "1^∞ 是未定式，必须先化到重要极限或取对数。", "规则模板");
        }
        m = RE_E_ZERO.matcher(flat);
        if (m.matches()) {
            String a = m.group(1);
            return new KnownSolution(expr.strip(), "e^" + a, List.of(
                    "这是 1^∞ 型。",
                    "用重要极限 lim(t→0)(1+t)^(1/t)=e。",
                    "令 t=" + a + "x，原式 → e^" + a + "。"), null, "规则模板");
        }
        m = RE_COS.matcher(flat);
        if (m.matches()) {
            String a = groupOrOne(m);
            String ans = a.equals("1") ? "1/2" : a + "²/2";
            String u = a.equals("1") ? "x" : a + "x";
            return new KnownSolution(expr.strip(), ans, List.of(
                    "u→0 时 1−cos u ~ u²/2。",
                    "令 u=" + u + "，原式 ~ (" + u + ")²/(2x²)。",
                    "所以极限为 " + ans + "。"), null, "规则模板");
        }
        return null;
    }

    private static String groupOrOne(Matcher m) {
        String g = m.group(1);
        return g == null || g.isEmpty() ? "1" : g;
    }

    private static String formatKnownSolution(KnownSolution s) {
        List<String> lines = new ArrayList<>();
        lines.add("（本地引擎 · 命中" + s.source() + "）");
        lines.add("题目：" + s.title());
        lines.add("答案：" + s.answer());
        if (s.steps() != null && !s.steps().isEmpty()) {
            lines.add("");
            lines.add("步骤：");
            for (int i = 0; i < s.steps().size() && i < 6; i++) {
                lines.add((i + 1) + ". " + s.steps().get(i));
            }
        }
        if (s.trap() != null && !s.trap().isEmpty()) {
            lines.add("");
            lines.add("最容易错：" + s.trap());
        }
        return String.join("\n", lines);
    }
}
