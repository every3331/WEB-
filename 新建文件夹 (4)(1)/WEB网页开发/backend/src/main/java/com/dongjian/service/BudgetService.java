package com.dongjian.service;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 公网演示的每日模型调用预算（单实例内存计数）。
 * DEMO_DAILY_LIMIT=0/空 表示不限制；达到上限后诊断与学伴回落本地引擎，视觉返回 429。
 * 对应旧版 web/lib/server/budget.ts。
 */
@Service
public class BudgetService {

    private final Environment env;
    private String day = "";
    private long used = 0;

    public BudgetService(Environment env) {
        this.env = env;
    }

    private static String today() {
        return LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
    }

    public double dailyLimit() {
        String raw = env.getProperty("DEMO_DAILY_LIMIT");
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            double n = Double.parseDouble(raw.trim());
            return Double.isFinite(n) && n > 0 ? n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void rollIfNeeded() {
        String t = today();
        if (!t.equals(day)) {
            day = t;
            used = 0;
        }
    }

    public synchronized Map<String, Object> budgetState() {
        rollIfNeeded();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("used", used);
        double limit = dailyLimit();
        if (limit == Math.rint(limit) && limit <= Long.MAX_VALUE) {
            out.put("limit", (long) limit);
        } else {
            out.put("limit", limit);
        }
        out.put("day", day);
        return out;
    }

    public synchronized boolean canUseModel() {
        rollIfNeeded();
        double limit = dailyLimit();
        return limit == 0 || used < limit;
    }

    public synchronized void recordModelCall() {
        rollIfNeeded();
        used++;
    }
}
