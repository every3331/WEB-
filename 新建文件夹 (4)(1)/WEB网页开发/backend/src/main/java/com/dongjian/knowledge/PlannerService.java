package com.dongjian.knowledge;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 前置闭包 → 拓扑深度排序 → 取前 N 步（不使用模型，可复现）。
 * 逐条移植自 web/lib/planner.ts。
 */
@Service
public class PlannerService {

    private final KnowledgeService knowledge;

    public PlannerService(KnowledgeService knowledge) {
        this.knowledge = knowledge;
    }

    private static final class Need {
        final String id;
        int count;
        boolean broken;

        Need(String id) {
            this.id = id;
        }
    }

    public PlanResult buildPlan(List<String> pendingIds, PlanHooks hooks, int maxSteps) {
        List<String> pend = new ArrayList<>();
        if (pendingIds != null) {
            for (String id : pendingIds) {
                if (knowledge.hasNode(id)) {
                    pend.add(id);
                }
            }
        }
        if (pend.isEmpty()) {
            return new PlanResult(List.of(), 0, "empty");
        }

        Map<String, Need> need = new LinkedHashMap<>();
        for (String id : pend) {
            String cur = id;
            int guard = 0;
            while (cur != null && knowledge.hasNode(cur) && guard++ < 14) {
                NodeInfo n = knowledge.node(cur);
                int m = hooks.masteryOf(cur);
                boolean isBroken = pend.contains(cur);
                if (isBroken || m < 70) {
                    Need entry = need.computeIfAbsent(cur, Need::new);
                    entry.count++;
                    if (isBroken) {
                        entry.broken = true;
                    }
                }
                cur = n.prereq();
            }
        }

        Map<String, Integer> memo = new HashMap<>();
        List<Need> list = new ArrayList<>(need.values());
        list.sort(Comparator
                .comparingInt((Need x) -> knowledge.depthOf(x.id, memo))
                .thenComparing(Comparator.comparingInt((Need x) -> x.count).reversed()));
        int limit = maxSteps > 0 ? maxSteps : 6;
        if (list.size() > limit) {
            list = new ArrayList<>(list.subList(0, limit));
        }

        List<PlanStep> steps = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Need x = list.get(i);
            NodeInfo n = knowledge.node(x.id);
            int m = hooks.masteryOf(x.id);
            PlanHooks.Evidence ev = hooks.evidenceOf(x.id);
            if (ev == null) {
                ev = new PlanHooks.Evidence(0, 0);
            }
            int depth = knowledge.depthOf(x.id, memo);
            String why;
            if (i == 0 && depth == 0) {
                why = "这条链的地基，先把它的定义过一遍";
            } else if (x.count >= 2) {
                why = "它同时是 " + x.count + " 个断点的前置，补它最划算";
            } else if (x.broken) {
                why = "你在这条链上确实断过，必须回补";
            } else {
                why = "它是后续内容的前置，掌握度还差一截";
            }
            steps.add(new PlanStep(
                    i + 1,
                    x.id,
                    n.code(),
                    n.label(),
                    n.level(),
                    n.book(),
                    m,
                    ev.ok(),
                    ev.n(),
                    why,
                    x.broken));
        }
        return new PlanResult(steps, pend.size(), "ok");
    }
}
