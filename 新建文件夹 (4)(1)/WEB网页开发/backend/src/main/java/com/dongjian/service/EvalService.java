package com.dongjian.service;

import com.dongjian.knowledge.Candidate;
import com.dongjian.knowledge.EvalItem;
import com.dongjian.knowledge.KnowledgeService;
import com.dongjian.knowledge.LocalDiagnosis;
import com.dongjian.knowledge.RecallService;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 召回评测：30 条人工标注，期望节点是否进入前 10；本地诊断 top-1 命中率。
 * 对应旧版 web/app/api/eval/route.ts。
 */
@Service
public class EvalService {

    private final KnowledgeService knowledge;
    private final RecallService recall;

    public EvalService(KnowledgeService knowledge, RecallService recall) {
        this.knowledge = knowledge;
        this.recall = recall;
    }

    public Map<String, Object> evaluate() {
        List<Map<String, Object>> misses = new ArrayList<>();
        int hit = 0;
        int total = knowledge.evalSet().size();
        double reciprocalRankSum = 0;
        double topScoreSum = 0;
        for (EvalItem item : knowledge.evalSet()) {
            List<Candidate> cands = recall.buildCandidates(item.q(), 10);
            int rank = -1;
            for (int i = 0; i < cands.size(); i++) {
                if (cands.get(i).id().equals(item.node())) {
                    rank = i;
                    break;
                }
            }
            if (rank >= 0) {
                hit++;
                reciprocalRankSum += 1.0 / (rank + 1);
            } else {
                Map<String, Object> miss = new LinkedHashMap<>();
                miss.put("q", item.q());
                miss.put("expect", item.node());
                misses.add(miss);
            }
            if (!cands.isEmpty()) {
                topScoreSum += cands.get(0).score();
            }
        }

        int top1 = 0;
        for (EvalItem item : knowledge.evalSet()) {
            try {
                LocalDiagnosis diag = recall.diagnoseLocal(item.q());
                if (diag.nodeId().equals(item.node())) {
                    top1++;
                }
            } catch (RuntimeException ignored) {
                // 与旧版一致：单条异常不影响整体评测
            }
        }

        Map<String, Object> recallAt10 = new LinkedHashMap<>();
        recallAt10.put("hit", hit);
        recallAt10.put("total", total);
        recallAt10.put("accuracy", accuracy(hit, total));
        recallAt10.put("mrr", round(reciprocalRankSum / Math.max(1, total)));
        recallAt10.put("avgTopScore", round(topScoreSum / Math.max(1, total)));
        recallAt10.put("misses", misses);

        Map<String, Object> localTop1 = new LinkedHashMap<>();
        localTop1.put("hit", top1);
        localTop1.put("total", total);
        localTop1.put("accuracy", accuracy(top1, total));

        Map<String, Object> retrieval = new LinkedHashMap<>();
        retrieval.put("method", "structured-graph-rag");
        retrieval.put("methodLabel", "结构化检索增强 · Graph-RAG");
        retrieval.put("corpusNodes", knowledge.nodes().size());
        retrieval.put("topK", 10);
        retrieval.put("evalSet", total);
        retrieval.put("note", "关键词/同义词/题型信号召回 + 教材片段 + 先修图上下文；模型只在候选内生成");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("recallAt10", recallAt10);
        out.put("localTop1", localTop1);
        out.put("retrieval", retrieval);
        return out;
    }

    private static double accuracy(int hit, int total) {
        double value = hit / (double) Math.max(1, total);
        return Math.round(value * 1000.0) / 1000.0;
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }
}
