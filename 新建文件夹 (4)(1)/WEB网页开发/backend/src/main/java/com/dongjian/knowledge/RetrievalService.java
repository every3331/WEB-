package com.dongjian.knowledge;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 可解释的结构化检索增强（Graph-RAG）：
 * 1) 关键词 / 同义词 / 题型信号打分，召回 Top-K 知识点；
 * 2) 每个命中附带命中词、教材片段、先修/后继图上下文；
 * 3) 与 DiagnosisService 共用同一份候选，模型只能在候选内生成，越界即拒绝。
 */
@Service
public class RetrievalService {

    public record Hit(
            String id,
            String label,
            String code,
            String level,
            String levelLabel,
            double score,
            String source,
            String sourceLabel,
            String prereq,
            List<String> matched,
            List<String> snippets,
            List<String> neighbors
    ) {
    }

    public record Trace(
            String method,
            String methodLabel,
            String description,
            int corpusNodes,
            int topK,
            int returned,
            double topScore,
            List<String> queryTerms,
            List<Hit> hits
    ) {
    }

    private static final String METHOD = "structured-graph-rag";
    private static final String METHOD_LABEL = "结构化检索增强 · Graph-RAG";
    private static final String DESCRIPTION = "关键词/同义词/题型信号召回 + 教材片段 + 先修/后继图上下文；模型只在 Top-K 候选内生成，越界即拒绝。";

    private final KnowledgeService knowledge;
    private final RecallService recall;

    public RetrievalService(KnowledgeService knowledge, RecallService recall) {
        this.knowledge = knowledge;
        this.recall = recall;
    }

    public Trace retrieve(String text, int limit) {
        int topK = Math.min(20, Math.max(1, limit));
        String query = text == null ? "" : text.strip();
        List<String> ids = recall.recallCandidates(query, topK);
        List<Hit> hits = new ArrayList<>();
        LinkedHashSet<String> terms = new LinkedHashSet<>();
        double topScore = 0;

        for (String id : ids) {
            NodeInfo n = knowledge.node(id);
            if (n == null) {
                continue;
            }
            double score = recall.scoreNode(query, n);
            if (hits.isEmpty()) {
                topScore = score;
            }
            List<String> matched = recall.matchedTerms(query, n);
            boolean lexical = score > 0;
            if (lexical && matched.isEmpty()) {
                matched = List.of("题型/结构信号命中");
            }
            for (String term : matched) {
                if (terms.size() < 10) {
                    terms.add(term);
                }
            }

            List<String> snippets = new ArrayList<>();
            Citations citation = recall.citationsFor(id);
            if (citation.one() != null && !citation.one().isBlank()) {
                snippets.add(citation.one());
            }
            if (citation.trap() != null && !citation.trap().isBlank()) {
                snippets.add("易错：" + citation.trap());
            }
            if (citation.tips() != null && !citation.tips().isEmpty()) {
                snippets.add("提示：" + citation.tips().get(0));
            }
            if (snippets.size() > 3) {
                snippets = new ArrayList<>(snippets.subList(0, 3));
            }

            List<String> neighbors = new ArrayList<>();
            if (n.prereq() != null && !n.prereq().isEmpty()) {
                NodeInfo pre = knowledge.node(n.prereq());
                if (pre != null) {
                    neighbors.add("先修：" + pre.code() + " " + pre.label());
                }
            }
            for (NodeInfo other : knowledge.nodes()) {
                if (neighbors.size() >= 4) {
                    break;
                }
                if (id.equals(other.prereq())) {
                    neighbors.add("后继：" + other.code() + " " + other.label());
                }
            }

            hits.add(new Hit(
                    id,
                    n.label(),
                    n.code(),
                    n.level(),
                    "sen".equals(n.level()) ? "高中" : "大学",
                    score,
                    lexical ? "lexical_signal" : "graph_fill",
                    lexical ? "关键词+题型信号" : "图谱/度数补齐",
                    n.prereq() == null ? "" : n.prereq(),
                    List.copyOf(matched),
                    List.copyOf(snippets),
                    List.copyOf(neighbors)
            ));
        }

        if (terms.isEmpty()) {
            terms.add("无显式关键词命中 · 图谱度数补齐");
        }
        return new Trace(
                METHOD,
                METHOD_LABEL,
                DESCRIPTION,
                knowledge.nodes().size(),
                topK,
                hits.size(),
                round3(topScore),
                List.copyOf(terms),
                List.copyOf(hits)
        );
    }

    private static double round3(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }
}
