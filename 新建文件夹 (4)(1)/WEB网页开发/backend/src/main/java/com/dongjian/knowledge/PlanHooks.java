package com.dongjian.knowledge;

/**
 * 与旧版 web/lib/planner.ts 的 PlanHooks 对应。
 */
public interface PlanHooks {

    int masteryOf(String id);

    Evidence evidenceOf(String id);

    record Evidence(int ok, int n) {
    }
}
