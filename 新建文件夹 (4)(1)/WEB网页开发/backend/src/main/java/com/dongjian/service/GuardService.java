package com.dongjian.service;

import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 轻量限流：按 IP + 接口维度计数；单实例内存态，固定 60 秒窗口。
 * 对应旧版 web/lib/server/guard.ts。
 */
@Service
public class GuardService {

    public record Gate(boolean ok, long retryAfterSeconds) {
    }

    private static final class Bucket {
        int count;
        long reset;
    }

    private final Map<String, Bucket> buckets = new HashMap<>();

    public synchronized Gate allowRequest(String ip, String scope, int limit, long windowMs) {
        String key = scope + ":" + (ip == null || ip.isEmpty() ? "local" : ip);
        long now = System.currentTimeMillis();
        Bucket bucket = buckets.get(key);
        if (bucket == null || now > bucket.reset) {
            bucket = new Bucket();
            bucket.reset = now + windowMs;
            buckets.put(key, bucket);
        }
        bucket.count++;
        if (buckets.size() > 2000) {
            buckets.entrySet().removeIf(e -> now > e.getValue().reset);
        }
        if (bucket.count > limit) {
            long retry = Math.max(1, (long) Math.ceil((bucket.reset - now) / 1000.0));
            return new Gate(false, retry);
        }
        return new Gate(true, 0);
    }

    public Gate allowRequest(String ip, String scope, int limit) {
        return allowRequest(ip, scope, limit, 60_000L);
    }
}
